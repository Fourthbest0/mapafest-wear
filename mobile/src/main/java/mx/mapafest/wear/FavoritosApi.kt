package mx.mapafest.wear

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val BASE = "https://mapafest-backend.onrender.com/api"

// El servidor rechazó el token (expiró o es inválido) → hay que login otra vez.
class TokenExpiradoException : Exception("Token expirado")

// GET /api/favoritos devuelve e.* de cada evento favorito del usuario.
// Devuelve solo los ids de evento. Lanza IOException / TokenExpiradoException.
fun idsFavoritos(token: String): Set<Int> {
    val conexion = abrir("$BASE/favoritos", token)
    try {
        val codigo = conexion.responseCode
        if (codigo == HttpURLConnection.HTTP_UNAUTHORIZED) throw TokenExpiradoException()
        if (codigo != HttpURLConnection.HTTP_OK) {
            throw IOException("El servidor respondió $codigo")
        }
        val texto = conexion.inputStream.bufferedReader().use { it.readText() }
        val arreglo = JSONArray(texto)
        return (0 until arreglo.length())
            .map { arreglo.getJSONObject(it).getInt("id") }
            .toSet()
    } finally {
        conexion.disconnect()
    }
}

// POST /api/favoritos {evento_id}. 409 (ya existe) también es éxito.
fun agregarFavorito(token: String, eventoId: Int) {
    val conexion = abrir("$BASE/favoritos", token, "POST")
    conexion.doOutput = true
    conexion.setRequestProperty("Content-Type", "application/json")
    try {
        conexion.outputStream.use {
            it.write(JSONObject().put("evento_id", eventoId).toString().toByteArray())
        }
        when (conexion.responseCode) {
            HttpURLConnection.HTTP_CREATED,
            HttpURLConnection.HTTP_OK,
            HttpURLConnection.HTTP_CONFLICT -> Unit
            HttpURLConnection.HTTP_UNAUTHORIZED -> throw TokenExpiradoException()
            else -> throw IOException("El servidor respondió ${conexion.responseCode}")
        }
    } finally {
        conexion.disconnect()
    }
}

// DELETE /api/favoritos/:evento_id. 404 (no estaba) también es éxito.
fun quitarFavorito(token: String, eventoId: Int) {
    val conexion = abrir("$BASE/favoritos/$eventoId", token, "DELETE")
    try {
        when (conexion.responseCode) {
            HttpURLConnection.HTTP_OK,
            HttpURLConnection.HTTP_NOT_FOUND -> Unit
            HttpURLConnection.HTTP_UNAUTHORIZED -> throw TokenExpiradoException()
            else -> throw IOException("El servidor respondió ${conexion.responseCode}")
        }
    } finally {
        conexion.disconnect()
    }
}

private fun abrir(url: String, token: String, metodo: String = "GET"): HttpURLConnection {
    val conexion = URL(url).openConnection() as HttpURLConnection
    conexion.connectTimeout = 15_000
    conexion.readTimeout = 60_000 // Render puede tardar en despertar
    conexion.requestMethod = metodo
    conexion.setRequestProperty("Authorization", "Bearer $token")
    return conexion
}
