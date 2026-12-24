package mx.mapafest.wear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val URL_EVENTOS = "https://mapafest-backend.onrender.com/api/eventos"
private const val PREFS_CACHE = "cache_eventos"

private val FORMATO_FECHA = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", Locale("es", "MX"))

// Evento público del backend (GET /api/eventos devuelve e.*).
data class EventoMovil(
    val id: Int,
    val nombre: String,
    val descripcion: String?,
    val fechaInicio: Instant,
    val fechaFin: Instant?,
    val categoria: String, // "pagado" | "gratuito"
    val imagenUrl: String?,
    val linkCompra: String?,
    val latitud: Double?,
    val longitud: Double?,
) {
    val esDePaga get() = categoria == "pagado"
    val color get() = if (esDePaga) Colores.DePaga else Colores.Gratis

    fun fechaLegible(): String = FORMATO_FECHA.format(fechaInicio.atZone(ZoneId.systemDefault()))

    fun fechaFinLegible(): String? = fechaFin?.let {
        FORMATO_FECHA.format(it.atZone(ZoneId.systemDefault()))
    }
}

// Respuesta del backend: el JSON crudo (para guardarlo en cache) y la
// lista ya filtrada (futuros, ordenados).
data class EventosCarga(val jsonCrudo: String, val eventos: List<EventoMovil>)

// Trae todos los eventos aprobados y deja solo los que no han pasado,
// del más próximo al más lejano. Bloqueante: llamar fuera del hilo
// principal. Lanza IOException si no hay conexión o el servidor falla.
fun descargarEventos(): EventosCarga {
    val conexion = URL(URL_EVENTOS).openConnection() as HttpURLConnection
    // Render "duerme": la primera petición puede tardar ~1 min.
    conexion.connectTimeout = 15_000
    conexion.readTimeout = 60_000
    try {
        if (conexion.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("El servidor respondió ${conexion.responseCode}")
        }
        val texto = conexion.inputStream.bufferedReader().use { it.readText() }
        return EventosCarga(texto, filtrarFuturos(JSONArray(texto)))
    } finally {
        conexion.disconnect()
    }
}

private fun filtrarFuturos(arreglo: JSONArray): List<EventoMovil> {
    val ahora = Instant.now()
    return (0 until arreglo.length())
        .map { parsearEvento(arreglo.getJSONObject(it)) }
        .filter { it.fechaInicio.isAfter(ahora) }
        .sortedBy { it.fechaInicio }
}

// Campos null del backend llegan como JSONObject.NULL: optString los
// devuelve como el texto "null", así que se revisa isNull primero.
private fun textoONull(json: JSONObject, campo: String): String? =
    if (json.isNull(campo)) null else json.optString(campo).ifEmpty { null }

private fun instanteONull(json: JSONObject, campo: String): Instant? =
    textoONull(json, campo)?.let { runCatching { Instant.parse(it) }.getOrNull() }

private fun numeroONull(json: JSONObject, campo: String): Double? =
    if (json.isNull(campo)) null else json.optDouble(campo).takeIf { !it.isNaN() }

private fun parsearEvento(json: JSONObject) = EventoMovil(
    id = json.getInt("id"),
    nombre = json.getString("nombre"),
    descripcion = textoONull(json, "descripcion"),
    fechaInicio = Instant.parse(json.getString("fecha_inicio")),
    fechaFin = instanteONull(json, "fecha_fin"),
    categoria = json.optString("categoria", "gratuito"),
    imagenUrl = textoONull(json, "imagen_url"),
    linkCompra = textoONull(json, "link_compra"),
    latitud = numeroONull(json, "latitud"),
    longitud = numeroONull(json, "longitud"),
)

// Últimos eventos descargados, guardados como JSON crudo para mostrar
// cuando no hay internet.
fun guardarEventosEnCache(context: Context, eventosJson: String) {
    context.getSharedPreferences(PREFS_CACHE, Context.MODE_PRIVATE).edit()
        .putString("eventos", eventosJson)
        .apply()
}

// Eventos guardados la última vez que hubo conexión, o null.
// Devuelve la lista ya filtrada (futuros, ordenados).
fun eventosEnCache(context: Context): List<EventoMovil>? {
    val texto = context.getSharedPreferences(PREFS_CACHE, Context.MODE_PRIVATE)
        .getString("eventos", null) ?: return null
    return try {
        filtrarFuturos(JSONArray(texto))
    } catch (e: Exception) {
        null
    }
}
