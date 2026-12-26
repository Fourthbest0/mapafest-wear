package mx.mapafest.wear

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val URL_CANJEAR = "https://mapafest-backend.onrender.com/api/auth/reloj/canjear"
private const val PREFERENCIAS = "cuenta_reloj"

data class Vinculacion(val token: String, val nombre: String)

// El servidor contestó, pero rechazó el código (inválido, expirado,
// ya usado o demasiados intentos). El mensaje viene del backend.
class CodigoRechazadoException(mensaje: String) : Exception(mensaje)

// Manda el código de 6 dígitos y recibe el token del reloj (dura 30 días).
// Lanza IOException si no hay conexión.
fun canjearCodigo(codigo: String): Vinculacion {
    val conexion = URL(URL_CANJEAR).openConnection() as HttpURLConnection
    conexion.connectTimeout = 15_000
    conexion.readTimeout = 60_000 // Render puede tardar en despertar
    conexion.requestMethod = "POST"
    conexion.doOutput = true
    conexion.setRequestProperty("Content-Type", "application/json")
    try {
        conexion.outputStream.use {
            it.write(JSONObject().put("codigo", codigo).toString().toByteArray())
        }
        if (conexion.responseCode == HttpURLConnection.HTTP_OK) {
            val json = JSONObject(conexion.inputStream.bufferedReader().use { it.readText() })
            return Vinculacion(json.getString("token"), json.getJSONObject("usuario").getString("nombre"))
        }
        // Los errores del backend vienen como { error } o { mensaje }.
        val cuerpo = conexion.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        val mensaje = runCatching {
            val json = JSONObject(cuerpo)
            json.optString("error").ifEmpty { json.optString("mensaje") }
        }.getOrDefault("")
        throw CodigoRechazadoException(mensaje.ifEmpty { "No se pudo vincular" })
    } finally {
        conexion.disconnect()
    }
}

// El token se guarda en SharedPreferences: es privado de la app y
// sobrevive a reinicios del reloj.
private fun preferencias(context: Context) =
    context.getSharedPreferences(PREFERENCIAS, Context.MODE_PRIVATE)

fun guardarVinculacion(context: Context, vinculacion: Vinculacion) {
    preferencias(context).edit()
        .putString("token", vinculacion.token)
        .putString("nombre", vinculacion.nombre)
        .apply()
}

// Token del reloj para llamar a la API (solo favoritos y reseñas).
// Null si el reloj no está vinculado.
fun tokenVinculado(context: Context): String? =
    preferencias(context).getString("token", null)

// Nombre de la cuenta vinculada, o null si el reloj no está vinculado.
fun nombreVinculado(context: Context): String? {
    val prefs = preferencias(context)
    return if (prefs.getString("token", null) != null) prefs.getString("nombre", null) else null
}

fun desvincular(context: Context) {
    preferencias(context).edit().clear().apply()
}

// Cuando el servidor responde 401 el token de 30 días ya no sirve.
// Se desvincula y se deja una marca para que la app pida vincular
// otra vez con un mensaje claro.
fun marcarSesionExpirada(context: Context) {
    desvincular(context) // clear() borra todo, incluida la marca
    preferencias(context).edit().putBoolean("sesion_expirada", true).apply()
}

fun sesionExpirada(context: Context): Boolean =
    preferencias(context).getBoolean("sesion_expirada", false)

fun limpiarSesionExpirada(context: Context) {
    preferencias(context).edit().remove("sesion_expirada").apply()
}

// Avisa a las pantallas abiertas cuando la vinculación cambia fuera de
// ellas (el servicio Data Layer guarda/borra la sesión en segundo
// plano). La versión solo sube; quien escucha vuelve a leer las prefs.
object CambiosVinculacion {
    private val _version = MutableStateFlow(0)
    val version = _version
    fun notificar() {
        _version.value++
    }
}
