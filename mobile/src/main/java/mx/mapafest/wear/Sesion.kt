package mx.mapafest.wear

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val URL_LOGIN = "https://mapafest-backend.onrender.com/api/auth/login"
private const val URL_CODIGO_RELOJ = "https://mapafest-backend.onrender.com/api/auth/reloj/codigo"
private const val PREFS_SESION = "sesion_movil"

data class Sesion(val token: String, val nombre: String)

// El servidor contestó pero rechazó las credenciales (401/403).
// El mensaje viene del backend cuando lo manda.
class CredencialesInvalidasException(mensaje: String) : Exception(mensaje)

// POST /api/auth/login con email y contraseña.
// Lanza IOException sin conexión y CredencialesInvalidasException si
// las credenciales no sirven. Bloqueante: llamar fuera del hilo principal.
fun iniciarSesion(email: String, password: String): Sesion {
    val conexion = URL(URL_LOGIN).openConnection() as HttpURLConnection
    conexion.connectTimeout = 15_000
    conexion.readTimeout = 60_000 // Render puede tardar en despertar
    conexion.requestMethod = "POST"
    conexion.doOutput = true
    conexion.setRequestProperty("Content-Type", "application/json")
    try {
        conexion.outputStream.use {
            it.write(
                JSONObject()
                    .put("email", email.trim())
                    .put("password", password)
                    .toString().toByteArray()
            )
        }
        val codigo = conexion.responseCode
        val cuerpo = if (codigo == HttpURLConnection.HTTP_OK) {
            conexion.inputStream.bufferedReader().use { it.readText() }
        } else {
            conexion.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }
        if (codigo == HttpURLConnection.HTTP_OK) {
            val json = JSONObject(cuerpo)
            return Sesion(json.getString("token"), json.getJSONObject("usuario").getString("nombre"))
        }
        // 401 = credenciales malas; otros errores traen { error|mensaje }.
        val mensaje = runCatching {
            val json = JSONObject(cuerpo)
            json.optString("error").ifEmpty { json.optString("mensaje") }
        }.getOrDefault("")
        if (codigo == 401 || codigo == 403) {
            throw CredencialesInvalidasException(mensaje.ifEmpty { "Credenciales inválidas" })
        }
        throw IOException("El servidor respondió $codigo")
    } finally {
        conexion.disconnect()
    }
}

// POST /api/auth/reloj/codigo con el JWT del usuario → código de 6
// dígitos que vence en ~5 minutos (uno solo activo por usuario).
// El reloj lo canjea por su token de 30 días con su flujo actual.
// Lanza TokenExpiradoException en 401 e IOException sin conexión.
// Bloqueante: llamar fuera del hilo principal.
fun generarCodigoReloj(token: String): String {
    val conexion = URL(URL_CODIGO_RELOJ).openConnection() as HttpURLConnection
    conexion.connectTimeout = 15_000
    conexion.readTimeout = 60_000 // Render puede tardar en despertar
    conexion.requestMethod = "POST"
    conexion.doOutput = true
    conexion.setRequestProperty("Authorization", "Bearer $token")
    try {
        conexion.outputStream.use { it.write(ByteArray(0)) }
        val codigo = conexion.responseCode
        val cuerpo = if (codigo == HttpURLConnection.HTTP_CREATED ||
            codigo == HttpURLConnection.HTTP_OK
        ) {
            conexion.inputStream.bufferedReader().use { it.readText() }
        } else {
            conexion.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }
        if (codigo == HttpURLConnection.HTTP_CREATED ||
            codigo == HttpURLConnection.HTTP_OK
        ) {
            return JSONObject(cuerpo).getString("codigo")
        }
        if (codigo == HttpURLConnection.HTTP_UNAUTHORIZED) throw TokenExpiradoException()
        throw IOException("El servidor respondió $codigo")
    } finally {
        conexion.disconnect()
    }
}

// La sesión se guarda en SharedPreferences: sobrevive a cerrar la app.
private fun prefs(context: Context) =
    context.getSharedPreferences(PREFS_SESION, Context.MODE_PRIVATE)

fun guardarSesion(context: Context, sesion: Sesion) {
    prefs(context).edit()
        .putString("token", sesion.token)
        .putString("nombre", sesion.nombre)
        .apply()
}

fun sesionGuardada(context: Context): Sesion? {
    val p = prefs(context)
    val token = p.getString("token", null) ?: return null
    return Sesion(token, p.getString("nombre", "") ?: "")
}

fun borrarSesion(context: Context) {
    prefs(context).edit().clear().apply()
}
