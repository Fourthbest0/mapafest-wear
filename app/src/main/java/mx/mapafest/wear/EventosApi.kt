package mx.mapafest.wear

import android.content.Context
import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val URL_RELOJ = "https://mapafest-backend.onrender.com/api/eventos/reloj"

// Colores por categoría, en formato ARGB (paleta de la web MapaFest).
const val COLOR_PAGADO = 0xFFFF3D7F.toInt()   // magenta de paga
const val COLOR_GRATUITO = 0xFF23D9D9.toInt() // cian gratis

private val FORMATO_FECHA = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale("es", "MX"))

data class Evento(
    val id: Int,
    val nombre: String,
    val fechaInicio: Instant,
    val categoria: String, // "pagado" | "gratuito"
) {
    val esDePaga get() = categoria == "pagado"
    val color get() = if (esDePaga) COLOR_PAGADO else COLOR_GRATUITO

    // El backend manda la fecha en UTC; aquí se muestra en la hora del reloj.
    fun fechaLegible(): String = FORMATO_FECHA.format(fechaInicio.atZone(ZoneId.systemDefault()))
}

// Pide los próximos eventos al backend. Es bloqueante: llamarla siempre
// fuera del hilo principal. Lanza IOException si no hay conexión, si el
// servidor no responde a tiempo o si responde con error.
fun obtenerEventos(): List<Evento> {
    val conexion = URL(URL_RELOJ).openConnection() as HttpURLConnection
    // El plan gratuito de Render "duerme" el servidor: la primera petición
    // puede tardar cerca de un minuto mientras despierta.
    conexion.connectTimeout = 15_000
    conexion.readTimeout = 60_000
    try {
        if (conexion.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("El servidor respondió ${conexion.responseCode}")
        }
        val texto = conexion.inputStream.bufferedReader().use { it.readText() }
        val arreglo = JSONArray(texto)
        return List(arreglo.length()) { i ->
            val json = arreglo.getJSONObject(i)
            Evento(
                id = json.getInt("id"),
                nombre = json.getString("nombre"),
                fechaInicio = Instant.parse(json.getString("fecha_inicio")),
                categoria = json.getString("categoria"),
            )
        }
    } finally {
        conexion.disconnect()
    }
}

// Últimos eventos descargados, para mostrarlos cuando no hay internet.
// Se guardan como JSON en SharedPreferences.
private const val PREFS_CACHE = "cache_eventos"

fun guardarEventosEnCache(context: Context, eventos: List<Evento>) {
    val arreglo = JSONArray()
    eventos.forEach { evento ->
        arreglo.put(
            org.json.JSONObject()
                .put("id", evento.id)
                .put("nombre", evento.nombre)
                .put("fecha_inicio", evento.fechaInicio.toString())
                .put("categoria", evento.categoria)
        )
    }
    context.getSharedPreferences(PREFS_CACHE, Context.MODE_PRIVATE).edit()
        .putString("eventos", arreglo.toString())
        .apply()
}

// Eventos guardados la última vez que hubo conexión, o null si nunca
// se pudo descargar la lista.
fun eventosEnCache(context: Context): List<Evento>? {
    val texto = context.getSharedPreferences(PREFS_CACHE, Context.MODE_PRIVATE)
        .getString("eventos", null) ?: return null
    return try {
        val arreglo = JSONArray(texto)
        List(arreglo.length()) { i ->
            val json = arreglo.getJSONObject(i)
            Evento(
                id = json.getInt("id"),
                nombre = json.getString("nombre"),
                fechaInicio = Instant.parse(json.getString("fecha_inicio")),
                categoria = json.getString("categoria"),
            )
        }
    } catch (e: Exception) {
        null
    }
}
