package mx.mapafest.wear

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val URL_RELOJ = "https://mapafest-backend.onrender.com/api/eventos/reloj"

// Colores por categoría, en formato ARGB.
const val COLOR_PAGADO = 0xFFFF00FF.toInt()   // magenta
const val COLOR_GRATUITO = 0xFF00FFFF.toInt() // cian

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
