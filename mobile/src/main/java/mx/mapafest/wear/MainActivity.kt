package mx.mapafest.wear

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

// Los tres estados posibles de la lista.
sealed interface Estado {
    data object Cargando : Estado
    // desdeCache = true cuando no hubo conexión y se muestran los
    // últimos eventos guardados.
    data class Listo(val eventos: List<EventoMovil>, val desdeCache: Boolean = false) : Estado
    data object SinConexion : Estado
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                // Sin navegación: un estado decide lista o detalle.
                var detalle by remember { mutableStateOf<EventoMovil?>(null) }
                Box(Modifier.fillMaxSize().background(Colores.Fondo)) {
                    val evento = detalle
                    if (evento == null) {
                        PantallaEventos(onEvento = { detalle = it })
                    } else {
                        PantallaDetalle(evento = evento, onVolver = { detalle = null })
                    }
                }
            }
        }
    }
}

@Composable
fun PantallaEventos(onEvento: (EventoMovil) -> Unit) {
    val context = LocalContext.current
    var estado by remember { mutableStateOf<Estado>(Estado.Cargando) }
    var intento by remember { mutableIntStateOf(0) }

    LaunchedEffect(intento) {
        estado = try {
            val carga = withContext(Dispatchers.IO) { descargarEventos() }
            guardarEventosEnCache(context, carga.jsonCrudo)
            Estado.Listo(carga.eventos)
        } catch (e: IOException) {
            eventosEnCache(context)?.let { Estado.Listo(it, desdeCache = true) }
                ?: Estado.SinConexion
        }
    }

    when (val actual = estado) {
        Estado.Cargando -> Mensaje {
            CircularProgressIndicator()
            Text("Cargando eventos…", color = Colores.Texto)
            Text(
                "La primera vez puede tardar hasta un minuto",
                fontSize = 12.sp,
                color = Colores.Texto.copy(alpha = 0.6f),
            )
        }

        Estado.SinConexion -> Mensaje {
            Text("Sin conexión", color = Colores.Texto, fontWeight = FontWeight.Bold)
            Text(
                "Revisa tu internet e intenta de nuevo",
                fontSize = 13.sp,
                color = Colores.Texto.copy(alpha = 0.7f),
            )
            BotonAccion("Reintentar") { intento++ }
        }

        is Estado.Listo ->
            if (actual.eventos.isEmpty()) {
                Mensaje {
                    Text("No hay eventos próximos", color = Colores.Texto)
                    BotonAccion("Actualizar") { intento++ }
                }
            } else {
                ListaEventos(actual.eventos, actual.desdeCache, onEvento, { intento++ })
            }
    }
}

@Composable
fun ListaEventos(
    eventos: List<EventoMovil>,
    desdeCache: Boolean,
    onEvento: (EventoMovil) -> Unit,
    onActualizar: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "Próximos eventos",
                color = Colores.Texto,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        if (desdeCache) {
            item {
                Text(
                    "Sin conexión · mostrando eventos guardados",
                    color = Colores.Ambar,
                    fontSize = 13.sp,
                )
            }
        }
        items(eventos) { evento ->
            TarjetaEvento(evento) { onEvento(evento) }
        }
        item {
            BotonAccion("Actualizar", onClick = onActualizar)
            androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 16.dp))
        }
    }
}

@Composable
fun TarjetaEvento(evento: EventoMovil, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, evento.color.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = Colores.Fondo,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                evento.nombre,
                color = evento.color,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 2,
            )
            Text(
                evento.fechaLegible(),
                color = Colores.Texto.copy(alpha = 0.8f),
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                if (evento.esDePaga) "De paga" else "Gratis",
                color = evento.color,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
fun PantallaDetalle(evento: EventoMovil, onVolver: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onVolver) {
            Text("← Volver", color = Colores.Texto)
        }
        Text(
            evento.nombre,
            color = evento.color,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            evento.fechaLegible(),
            color = Colores.Texto,
            fontSize = 15.sp,
        )
        evento.fechaFinLegible()?.let {
            Text("Termina: $it", color = Colores.Texto.copy(alpha = 0.7f), fontSize = 13.sp)
        }
        Text(
            if (evento.esDePaga) "De paga" else "Gratis",
            color = evento.color,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        evento.descripcion?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = Colores.Texto.copy(alpha = 0.85f), fontSize = 14.sp)
        }
        evento.linkCompra?.takeIf { it.isNotBlank() }?.let { link ->
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = evento.color),
            ) {
                Text("Comprar boletos", color = Colores.Fondo)
            }
        }
        evento.latitud?.let { lat ->
            evento.longitud?.let { lng ->
                Text(
                    "Ubicación: $lat, $lng",
                    color = Colores.Texto.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
fun BotonAccion(texto: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Colores.Ambar),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Text(texto, color = Colores.Fondo)
    }
}

@Composable
fun Mensaje(contenido: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = { contenido() },
    )
}
