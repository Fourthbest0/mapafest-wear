package mx.mapafest.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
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
private const val CANAL_AVISOS = "avisos_eventos"
private const val TRABAJO_AVISOS = "avisos_favoritos"
private const val HORAS_ENTRE_AVISO_E_INICIO = 24L
private const val HORAS_MAXIMAS_PARA_AVISAR = 48L
private const val INTERVALO_TRABAJO_HORAS = 6L
private val FORMATO_FECHA_AVISO =
    DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale("es", "MX"))

// Decisión pura: ¿hay que avisar de este evento ahora?
// Sí cuando falta entre 24 y 48 horas para que empiece: "un día antes"
// con margen para que el trabajo periódico (cada 6 h) siempre lo atrape.
// Si el evento ya pasó o está muy lejos, no se avisa.
fun debeAvisar(fechaInicio: Instant, ahora: Instant): Boolean {
    val horas = Duration.between(ahora, fechaInicio).toHours()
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

// Revisa favoritos en segundo plano y notifica los eventos que están
// a ~un día de empezar y aún no se han avisado.
class AvisosFavoritosWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val token = tokenVinculado(applicationContext) ?: return Result.success()
        val favoritos = try {
            obtenerFavoritos(token)
        } catch (e: TokenExpiradoException) {
            // El token de 30 días venció: la app pedirá vincular otra vez.
            marcarSesionExpirada(applicationContext)
            return Result.success()
        } catch (e: IOException) {
            return Result.retry() // sin red o servidor dormido: reintenta luego
        } catch (e: Exception) {
            return Result.failure()
        }

        val avisados = avisosYaEnviados(applicationContext)
        val ahora = Instant.now()
        for (evento in favoritos) {
            if (debeAvisar(evento.fechaInicio, ahora) && avisados.add(evento.id)) {
                avisar(applicationContext, evento.id, evento.nombre, evento.fechaInicio)
            }
        }
        guardarAvisosEnviados(applicationContext, avisados)
        return Result.success()
    }

    private data class Favorito(val id: Int, val nombre: String, val fechaInicio: Instant)

    // El servidor rechazó el token del reloj (expiró o es inválido).
class TokenExpiradoException : Exception("Token expirado")

// GET /api/favoritos devuelve e.* de cada evento: id, nombre,
    // fecha_inicio, categoria (ISO 8601 en UTC).
    private fun obtenerFavoritos(token: String): List<Favorito> {
        val conexion = URL(URL_FAVORITOS).openConnection() as HttpURLConnection
        conexion.connectTimeout = 15_000
        conexion.readTimeout = 60_000
        conexion.setRequestProperty("Authorization", "Bearer $token")
        try {
            if (conexion.responseCode == HttpURLConnection.HTTP_UNAUTHORIZED) {
                throw TokenExpiradoException()
            }
            if (conexion.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("El servidor respondió ${conexion.responseCode}")
            }
            val texto = conexion.inputStream.bufferedReader().use { it.readText() }
            val arreglo = JSONArray(texto)
            return List(arreglo.length()) { i ->
                val json = arreglo.getJSONObject(i)
                Favorito(
                    id = json.getInt("id"),
                    nombre = json.getString("nombre"),
                    fechaInicio = Instant.parse(json.getString("fecha_inicio")),
                )
            }
        } finally {
            conexion.disconnect()
        }
    }
}

private const val PREFS_AVISOS = "avisos_enviados"

private fun avisosYaEnviados(context: Context): MutableSet<Int> =
    context.getSharedPreferences(PREFS_AVISOS, Context.MODE_PRIVATE)
        .getStringSet("ids", emptySet())
        ?.mapNotNull { it.toIntOrNull() }
        ?.toMutableSet() ?: mutableSetOf()

private fun guardarAvisosEnviados(context: Context, ids: Set<Int>) {
    context.getSharedPreferences(PREFS_AVISOS, Context.MODE_PRIVATE).edit()
        .putStringSet("ids", ids.map { it.toString() }.toSet())
        .apply()
}

// Crea el canal de notificaciones (una sola vez) y publica el aviso.
// Si el usuario negó el permiso (Android 13+) no truena: simplemente
// no se muestra nada.
fun avisar(context: Context, idEvento: Int, nombre: String, fechaInicio: Instant) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
        android.content.pm.PackageManager.PERMISSION_GRANTED
    ) return

    manager.createNotificationChannel(
        NotificationChannel(
            CANAL_AVISOS, "Avisos de eventos", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avisos un día antes de tus eventos favoritos"
            enableVibration(true)
        }
    )

    val abrirApp = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    val notificacion = NotificationCompat.Builder(context, CANAL_AVISOS)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Mañana: $nombre")
        .setContentText(
            "${FORMATO_FECHA_AVISO.format(fechaInicio.atZone(ZoneId.systemDefault()))} · toca para ver el evento"
        )
        .setContentIntent(abrirApp)
        .setAutoCancel(true)
        .build()

    // Un id distinto por evento evita que un aviso pise a otro.
    manager.notify(1000 + idEvento, notificacion)
}

// Aviso de prueba para la demo: no depende de favoritos ni de fechas.
fun enviarAvisoPrueba(context: Context) {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
        android.content.pm.PackageManager.PERMISSION_GRANTED
    ) return

    manager.createNotificationChannel(
        NotificationChannel(
            CANAL_AVISOS, "Avisos de eventos", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avisos un día antes de tus eventos favoritos"
            enableVibration(true)
        }
    )

    val abrirApp = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    val notificacion = NotificationCompat.Builder(context, CANAL_AVISOS)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Prueba MapaFest")
        .setContentText("Así se vería un aviso de evento")
        .setContentIntent(abrirApp)
        .setAutoCancel(true)
        .build()
    manager.notify(999, notificacion)
}
