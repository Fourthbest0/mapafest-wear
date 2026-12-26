package mx.mapafest.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val URL_FAVORITOS = "https://mapafest-backend.onrender.com/api/favoritos"
private const val URL_RESENAS_MIAS = "https://mapafest-backend.onrender.com/api/resenas/mias"
private const val CANAL_AVISOS = "avisos_eventos"
private const val CANAL_CALIFICAR = "calificar_eventos"
private const val CANAL_VER_EVENTO = "ver_en_reloj"
private const val TRABAJO_AVISOS = "avisos_favoritos"
private const val TRABAJO_AVISOS_AHORA = "avisos_favoritos_ahora"
private const val HORAS_ENTRE_AVISO_E_INICIO = 24L // solo para reseñas
private const val HORAS_MAXIMAS_PARA_AVISAR = 48L
private const val INTERVALO_TRABAJO_HORAS = 6L
private const val TAG = "AvisosFavoritosWorker"
private const val TAG_AVISOS = "Avisos"
private val FORMATO_FECHA_AVISO =
    DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale("es", "MX"))

// Decisión pura: ¿en qué etapa de aviso está este evento?
// Devuelve 48 si faltan entre 24 y 48 h, 24 si faltan menos de 24 h
// (el evento aún no empieza), o null si ya empezó o falta demasiado.
// Así cada favorito puede avisar dos veces: una por etapa.
fun etapaAviso(fechaInicio: Instant, ahora: Instant): Int? {
    // isBefore en vez de toHours: un evento que ya empezó hace minutos
    // no debe avisar (toHours truncaría a 0 y lo marcaría como "ahora").
    if (fechaInicio.isBefore(ahora)) return null
    val falta = Duration.between(ahora, fechaInicio)
    return when {
        falta < Duration.ofHours(24) -> 24
        falta < Duration.ofHours(HORAS_MAXIMAS_PARA_AVISAR) -> 48
        else -> null
    }
}

// Decisión pura: ¿toca pedir calificación de este evento?
// Sí cuando terminó hace entre 24 y 48 horas (un día después), usando
// fecha_fin si existe o fecha_inicio si no. Ventana propia (24–48 h
// después de terminar), distinta de la de avisos previos.
// para que el worker de 6 h siempre la atrape.
fun debePedirResena(termino: Instant, ahora: Instant): Boolean {
    val horas = Duration.between(termino, ahora).toHours()
    return horas >= HORAS_ENTRE_AVISO_E_INICIO && horas < HORAS_MAXIMAS_PARA_AVISAR
}

// Programa la revisión periódica de favoritos. Se puede llamar varias
// veces sin problema: el trabajo es único (KEEP no duplica).
fun programarAvisos(context: Context) {
    val restricciones = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()
    val trabajo = PeriodicWorkRequestBuilder<AvisosFavoritosWorker>(
        INTERVALO_TRABAJO_HORAS, TimeUnit.HOURS
    ).setConstraints(restricciones).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        TRABAJO_AVISOS, ExistingPeriodicWorkPolicy.KEEP, trabajo
    )
}

// Cancela los avisos periódicos y cualquier revisión pendiente.
// Se usa al desvincular el reloj desde el celular.
fun cancelarAvisos(context: Context) {
    val wm = WorkManager.getInstance(context)
    wm.cancelUniqueWork(TRABAJO_AVISOS)
    wm.cancelUniqueWork(TRABAJO_AVISOS_AHORA)
}

// Corre el mismo worker una sola vez, ya (al abrir/volver a la app o
// tras vincular), sin esperar al ciclo de 6 h. KEEP evita encolar otro
// si ya hay uno corriendo; los ids en prefs impiden repetir avisos.
fun revisarAvisosAhora(context: Context) {
    val restricciones = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()
    val trabajo = OneTimeWorkRequestBuilder<AvisosFavoritosWorker>()
        .setConstraints(restricciones)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        TRABAJO_AVISOS_AHORA, ExistingWorkPolicy.KEEP, trabajo
    )
}

// El servidor rechazó el token del reloj (expiró o es inválido).
class TokenExpiradoException : Exception("Token expirado")

// Evento favorito tal como lo devuelve GET /api/favoritos (e.*).
// fechaFin es null cuando el evento no tiene fecha de fin — en JSON
// llega como null, no como cadena vacía.
internal data class FavoritoApi(
    val id: Int,
    val nombre: String,
    val fechaInicio: Instant,
    val fechaFin: Instant?,
)

// Parsea el arreglo de favoritos. internal para poder probarlo en tests.
internal fun parsearFavoritos(arreglo: JSONArray): List<FavoritoApi> =
    List(arreglo.length()) { i ->
        val json = arreglo.getJSONObject(i)
        FavoritoApi(
            id = json.getInt("id"),
            nombre = json.getString("nombre"),
            fechaInicio = Instant.parse(json.getString("fecha_inicio")),
            // OJO: optString sobre un null de JSON devuelve el texto "null"
            // (no ""), y Instant.parse("null") truena. isNull lo detecta.
            fechaFin = if (json.isNull("fecha_fin")) {
                null
            } else {
                Instant.parse(json.getString("fecha_fin"))
            },
        )
    }

// Revisa favoritos en segundo plano: avisa ~un día antes de que empiecen
// y pide calificación ~un día después de que terminen (si no hay reseña).
class AvisosFavoritosWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val token = tokenVinculado(applicationContext)
        if (token == null) {
            Log.d(TAG_AVISOS, "Sin token: no hay favoritos que revisar")
            return Result.success()
        }
        val favoritos = try {
            obtenerFavoritos(token)
        } catch (e: TokenExpiradoException) {
            // El token de 30 días venció: la app pedirá vincular otra vez.
            marcarSesionExpirada(applicationContext)
            return Result.success()
        } catch (e: IOException) {
            Log.w(TAG, "Sin conexión o servidor no responde", e)
            return Result.retry() // sin red o servidor dormido: reintenta luego
        } catch (e: Exception) {
            Log.e(TAG, "Fallo al revisar favoritos", e)
            return Result.failure()
        }

        // Si las notificaciones o el canal están apagados, avisar() no
        // mostraría nada: mejor no gastar los ids, así cuando el usuario
        // reactive los avisos el evento se notifica en el siguiente ciclo.
        val puedeNotificar = tienePermisoNotificaciones(applicationContext) &&
            canalNotificacionesApagado(applicationContext) == null
        if (!puedeNotificar) {
            Log.d(
                TAG_AVISOS,
                "Notificaciones o canal apagados: ${favoritos.size} favoritos recibidos, no se marca nada"
            )
            return Result.success()
        }

        val ahora = Instant.now()
        Log.d(TAG_AVISOS, "Favoritos recibidos: ${favoritos.size}")

        // --- Avisos previos al evento: hasta dos por favorito ---
        // Clave = "id|fechaMillis|etapa": si la fecha del evento cambia,
        // las claves viejas se limpian y el evento cuenta como nuevo.
        val avisados = avisosYaEnviados(applicationContext)
        for (evento in favoritos) {
            val prefijo = "${evento.id}|"
            val millis = evento.fechaInicio.toEpochMilli()
            avisados.removeAll {
                it.startsWith(prefijo) && !it.startsWith("$prefijo$millis|")
            }
            val etapa = etapaAviso(evento.fechaInicio, ahora)
            val horas = Duration.between(ahora, evento.fechaInicio).toHours()
            when {
                etapa != null && "$prefijo$millis|$etapa" in avisados -> Log.d(
                    TAG_AVISOS,
                    "Evento ${evento.id} (${evento.nombre}): etapa $etapa ya avisada, faltan ${horas}h"
                )
                etapa != null -> {
                    avisar(applicationContext, evento.id, evento.nombre, evento.fechaInicio)
                    avisados.add("$prefijo$millis|$etapa")
                    Log.d(
                        TAG_AVISOS,
                        "Evento ${evento.id} (${evento.nombre}): avisado etapa $etapa, faltan ${horas}h"
                    )
                }
                else -> Log.d(
                    TAG_AVISOS,
                    "Evento ${evento.id} (${evento.nombre}): fuera de ventana, faltan ${horas}h"
                )
            }
        }
        guardarAvisosEnviados(applicationContext, avisados)

        // --- Petición de calificación un día después ---
        val yaResenados = try {
            obtenerResenasMias(token)
        } catch (e: Exception) {
            Log.w(TAG, "No se pudieron leer las reseñas", e)
            emptySet() // si falla esta consulta no bloquea los avisos
        }
        val resenasAvisadas = resenasYaSolicitadas(applicationContext)
        for (evento in favoritos) {
            val termino = evento.fechaFin ?: evento.fechaInicio
            if (debePedirResena(termino, ahora) &&
                evento.id !in yaResenados &&
                resenasAvisadas.add(evento.id)
            ) {
                avisarCalificar(applicationContext, evento.id, evento.nombre)
            }
        }
        guardarResenasSolicitadas(applicationContext, resenasAvisadas)

        return Result.success()
    }

    // GET /api/favoritos devuelve e.* de cada evento: id, nombre,
    // fecha_inicio, fecha_fin, categoria (ISO 8601 en UTC).
    private fun obtenerFavoritos(token: String): List<FavoritoApi> {
        val conexion = abrirConexionAutenticada(URL_FAVORITOS, token)
        try {
            val texto = conexion.inputStream.bufferedReader().use { it.readText() }
            return parsearFavoritos(JSONArray(texto))
        } finally {
            conexion.disconnect()
        }
    }

    // GET /api/resenas/mias devuelve las reseñas del usuario; aquí solo
    // importan los evento_id para no pedir calificar dos veces.
    private fun obtenerResenasMias(token: String): Set<Int> {
        val conexion = abrirConexionAutenticada(URL_RESENAS_MIAS, token)
        try {
            val texto = conexion.inputStream.bufferedReader().use { it.readText() }
            val arreglo = JSONArray(texto)
            return (0 until arreglo.length()).map { i ->
                arreglo.getJSONObject(i).getInt("evento_id")
            }.toSet()
        } finally {
            conexion.disconnect()
        }
    }

    private fun abrirConexionAutenticada(url: String, token: String): HttpURLConnection {
        val conexion = URL(url).openConnection() as HttpURLConnection
        conexion.connectTimeout = 15_000
        conexion.readTimeout = 60_000 // Render puede tardar en despertar
        conexion.setRequestProperty("Authorization", "Bearer $token")
        when (conexion.responseCode) {
            HttpURLConnection.HTTP_UNAUTHORIZED -> throw TokenExpiradoException()
            HttpURLConnection.HTTP_OK -> return conexion
            else -> throw IOException("El servidor respondió ${conexion.responseCode}")
        }
    }
}

// ---- Preferencias de avisos ya enviados ----

private const val PREFS_AVISOS = "avisos_enviados"

private fun idsGuardados(context: Context, llave: String): MutableSet<Int> =
    context.getSharedPreferences(PREFS_AVISOS, Context.MODE_PRIVATE)
        .getStringSet(llave, emptySet())
        ?.mapNotNull { it.toIntOrNull() }
        ?.toMutableSet() ?: mutableSetOf()

private fun guardarIds(context: Context, llave: String, ids: Set<Int>) {
    context.getSharedPreferences(PREFS_AVISOS, Context.MODE_PRIVATE).edit()
        .putStringSet(llave, ids.map { it.toString() }.toSet())
        .apply()
}

// Claves "id|fechaMillis|etapa" de avisos ya enviados (hasta 2 por
// evento). Se guardan como string set; las de fecha vieja se limpian
// solas en el worker cuando detecta que cambió fecha_inicio.
private fun avisosYaEnviados(context: Context): MutableSet<String> =
    context.getSharedPreferences(PREFS_AVISOS, Context.MODE_PRIVATE)
        .getStringSet("avisos_eventos", emptySet())
        ?.toMutableSet() ?: mutableSetOf()

private fun guardarAvisosEnviados(context: Context, claves: Set<String>) {
    context.getSharedPreferences(PREFS_AVISOS, Context.MODE_PRIVATE).edit()
        .putStringSet("avisos_eventos", claves)
        .apply()
}

private fun resenasYaSolicitadas(context: Context) = idsGuardados(context, "resenas")
private fun guardarResenasSolicitadas(context: Context, ids: Set<Int>) =
    guardarIds(context, "resenas", ids)

// ---- Notificaciones ----

private fun tienePermisoNotificaciones(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED

// Si la app puede notificar pero el usuario apagó uno de nuestros
// canales en los ajustes del sistema, devuelve el id de ese canal.
// Si el canal todavía no existe (nunca se ha enviado un aviso) o está
// activo, devuelve null.
fun canalNotificacionesApagado(context: Context): String? {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    return listOf(CANAL_AVISOS, CANAL_CALIFICAR, CANAL_VER_EVENTO).firstOrNull { id ->
        manager.getNotificationChannel(id)?.importance == NotificationManager.IMPORTANCE_NONE
    }
}

private fun crearCanal(manager: NotificationManager, id: String, nombre: String, descripcion: String) {
    manager.createNotificationChannel(
        NotificationChannel(id, nombre, NotificationManager.IMPORTANCE_DEFAULT).apply {
            this.description = descripcion
            enableVibration(true)
        }
    )
}

// PendingIntent que abre MainActivity; extras permite mandar a la
// pantalla de calificación cuando el aviso es de reseña.
private fun pendingIntentApp(context: Context, vararg extras: Pair<String, Any>): PendingIntent {
    val intent = Intent(context, MainActivity::class.java)
    extras.forEach { (llave, valor) ->
        when (valor) {
            is Int -> intent.putExtra(llave, valor)
            is String -> intent.putExtra(llave, valor)
        }
    }
    return PendingIntent.getActivity(
        context, 0, intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

// Crea el canal de notificaciones (una sola vez) y publica el aviso.
// Si el usuario negó el permiso (Android 13+) no truena: simplemente
// no se muestra nada.
fun avisar(context: Context, idEvento: Int, nombre: String, fechaInicio: Instant) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (!tienePermisoNotificaciones(context)) return

    crearCanal(
        manager, CANAL_AVISOS, "Avisos de eventos",
        "Avisos un día antes de tus eventos favoritos"
    )

    val inicio = fechaInicio.atZone(ZoneId.systemDefault())
    val falta = Duration.between(Instant.now(), fechaInicio)
    val textoFalta = if (falta.toHours() < 1) "empieza en menos de 1 h"
    else "faltan ~${falta.toHours()} h"
    val notificacion = NotificationCompat.Builder(context, CANAL_AVISOS)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(nombre)
        // Fecha completa + horas restantes: ya no se asume "Mañana".
        .setContentText(
            "Empieza ${FORMATO_FECHA_AVISO.format(inicio)} ($textoFalta) · toca para ver"
        )
        .setContentIntent(pendingIntentApp(context))
        .setAutoCancel(true)
        .build()

    // Un id distinto por evento evita que un aviso pise a otro.
    manager.notify(1000 + idEvento, notificacion)
}

// Aviso para calificar un evento que terminó hace ~un día. Al tocarlo
// se abre la pantalla de calificación de ese evento.
fun avisarCalificar(context: Context, idEvento: Int, nombre: String) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (!tienePermisoNotificaciones(context)) return

    crearCanal(
        manager, CANAL_CALIFICAR, "Calificar eventos",
        "Un día después de tus eventos favoritos, para darles estrellas"
    )

    val notificacion = NotificationCompat.Builder(context, CANAL_CALIFICAR)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("¿Qué tal estuvo $nombre?")
        .setContentText("Califícalo de 1 a 5 estrellas")
        .setContentIntent(
            pendingIntentApp(context, "resenar_evento_id" to idEvento, "resenar_nombre" to nombre)
        )
        .setAutoCancel(true)
        .build()

    manager.notify(2000 + idEvento, notificacion)
}

// Aviso "Ver en el reloj": llega por Data Layer cuando el cel manda un
// evento y la app está cerrada. Al tocarlo abre el detalle del evento.
// Si el permiso está denegado no truena: solo se registra en Logcat.
fun avisarVerEvento(context: Context) {
    if (!tienePermisoNotificaciones(context)) {
        Log.w(TAG_AVISOS, "Sin permiso de notificaciones: no se muestra 'ver en el reloj'")
        return
    }
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    crearCanal(
        manager, CANAL_VER_EVENTO, "Ver en el reloj",
        "Cuando el celular te manda un evento para ver"
    )
    val pendiente = EventoParaVer.pendiente(context)
    val notificacion = NotificationCompat.Builder(context, CANAL_VER_EVENTO)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("MapaFest")
        .setContentText(
            pendiente?.nombre?.ifBlank { null }
                ?.let { "Toca para ver $it" }
                ?: "Toca para ver el evento"
        )
        .setContentIntent(pendingIntentApp(context, "abrir_evento" to 1))
        .setAutoCancel(true)
        .build()
    manager.notify(3000 + (pendiente?.id ?: 0), notificacion)
}

// Aviso de prueba para la demo: no depende de favoritos ni de fechas.
fun enviarAvisoPrueba(context: Context) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (!tienePermisoNotificaciones(context)) return

    crearCanal(
        manager, CANAL_AVISOS, "Avisos de eventos",
        "Avisos un día antes de tus eventos favoritos"
    )

    val notificacion = NotificationCompat.Builder(context, CANAL_AVISOS)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Prueba MapaFest")
        .setContentText("Así se vería un aviso de evento")
        .setContentIntent(pendingIntentApp(context))
        .setAutoCancel(true)
        .build()
    manager.notify(999, notificacion)
}
