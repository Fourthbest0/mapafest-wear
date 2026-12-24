package mx.mapafest.wear

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val URL_RESENAS = "https://mapafest-backend.onrender.com/api/resenas"

// POST /api/resenas — crea la reseña del usuario para el evento con la
// calificación elegida. No se manda comentario: el backend conserva el
// comentario que ya exista (web) cuando no se envía uno nuevo.
// Lanza IOException si falla la red/servidor y TokenExpiradoException
// si el token ya no sirve. Bloqueante: llamar fuera del hilo principal.
fun enviarResena(token: String, eventoId: Int, calificacion: Int) {
    val conexion = URL(URL_RESENAS).openConnection() as HttpURLConnection
    conexion.connectTimeout = 15_000
    conexion.readTimeout = 60_000
    conexion.requestMethod = "POST"
    conexion.doOutput = true
    conexion.setRequestProperty("Content-Type", "application/json")
    conexion.setRequestProperty("Authorization", "Bearer $token")
    try {
        conexion.outputStream.use {
            it.write(
                JSONObject()
                    .put("evento_id", eventoId)
                    .put("calificacion", calificacion)
                    .toString().toByteArray()
            )
        }
        when (conexion.responseCode) {
            HttpURLConnection.HTTP_CREATED, HttpURLConnection.HTTP_OK -> return
            HttpURLConnection.HTTP_UNAUTHORIZED -> throw TokenExpiradoException()
            else -> throw IOException("El servidor respondió ${conexion.responseCode}")
        }
    } finally {
        conexion.disconnect()
    }
}

// Pantalla para calificar de 1 a 5 estrellas el evento que llegó por
// notificación (o desde Cuenta). Solo manda calificación, sin
// comentario, para no pisar un comentario escrito desde la web.
@Composable
fun PantallaResena(
    eventoId: Int,
    nombreEvento: String,
    onVolver: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var seleccion by remember { mutableIntStateOf(0) }
    var enviando by remember { mutableStateOf(false) }
    var hecho by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    if (hecho) {
        Mensaje {
            Text("¡Gracias por calificar!", fontWeight = FontWeight.Bold)
            Text(nombreEvento, textAlign = TextAlign.Center)
            CompactChip(onClick = onVolver, label = { Text("Volver") })
        }
        return
    }

    ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                "Califica $nombreEvento",
                color = Colores.Texto,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        item {
            Text(
                if (seleccion == 0) "Toca una estrella"
                else "★".repeat(seleccion) + "☆".repeat(5 - seleccion),
                color = Colores.Ambar,
                fontSize = 28.sp,
                textAlign = TextAlign.Center,
            )
        }
        item {
            Column(
                modifier = Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (enviando) {
                    CircularProgressIndicator()
                } else {
                    (1..5).forEach { estrellas ->
                        CompactChip(
                            enabled = !enviando,
                            onClick = {
                                seleccion = estrellas
                                scope.launch {
                                    enviando = true
                                    error = null
                                    try {
                                        val token = tokenVinculado(context)
                                            ?: throw IOException("Sin vincular")
                                        withContext(Dispatchers.IO) {
                                            enviarResena(token, eventoId, estrellas)
                                        }
                                        hecho = true
                                    } catch (e: TokenExpiradoException) {
                                        marcarSesionExpirada(context)
                                        error = "Sesión expirada: vuelve a vincular"
                                    } catch (e: IOException) {
                                        error = "Sin conexión, intenta de nuevo"
                                    } finally {
                                        enviando = false
                                    }
                                }
                            },
                            label = { Text("★".repeat(estrellas), color = Colores.Ambar) },
                        )
                    }
                }
                error?.let {
                    Text(it, color = androidx.compose.ui.graphics.Color(0xFFFF6B6B))
                }
                CompactChip(onClick = onVolver, label = { Text("Ahora no") })
            }
        }
    }
}
