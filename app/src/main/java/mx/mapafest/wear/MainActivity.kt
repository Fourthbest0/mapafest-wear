package mx.mapafest.wear

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

// Los tres estados posibles de la pantalla.
sealed interface Estado {
    data object Cargando : Estado
    // desdeCache = true cuando no hubo conexión y se muestran los
    // últimos eventos guardados.
    data class Listo(val eventos: List<Evento>, val desdeCache: Boolean = false) : Estado
    data object SinConexion : Estado
}

class MainActivity : ComponentActivity() {

    // Android 13+ pide el permiso de notificaciones en ejecución.
    // Si el usuario lo niega, la app sigue igual: solo no llegan avisos.
    private val pedirNotificaciones = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no hace falta guardar la respuesta */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        programarAvisos(this)
        revisarAvisosAhora(this) // primera revisión sin esperar 6 h
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pedirNotificaciones.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            MaterialTheme {
                // Fondo de la web MapaFest detrás de todas las pantallas.
                Box(Modifier.fillMaxSize().background(Colores.Fondo)) {
                // Sin librería de navegación: solo alternamos entre pantallas.
                // La notificación de calificación llega con extras en el intent.
                var resenaId by remember {
                    mutableStateOf(intent.getIntExtra("resenar_evento_id", -1))
                }
                val resenaNombre = remember {
                    intent.getStringExtra("resenar_nombre") ?: ""
                }
                var enCuenta by remember { mutableStateOf(false) }
                if (resenaId > 0) {
                    PantallaResena(
                        eventoId = resenaId,
                        nombreEvento = resenaNombre,
                        onVolver = { resenaId = -1 },
                    )
                } else if (enCuenta) {
                    PantallaCuenta(onVolver = { enCuenta = false })
                } else {
                    PantallaEventos(onCuenta = { enCuenta = true })
                }
                }
            }
        }
    }
}

@Composable
fun PantallaEventos(onCuenta: () -> Unit) {
    val context = LocalContext.current
    var estado by remember { mutableStateOf<Estado>(Estado.Cargando) }
    // Cada vez que cambia "intento" se vuelve a ejecutar la carga
    // (botón Reintentar y también al volver a la app desde ON_RESUME).
    var intento by remember { mutableIntStateOf(0) }
    RecargarAlVolver {
        intento++
        revisarAvisosAhora(context) // y revisar favoritos al volver
    }

    LaunchedEffect(intento) {
        estado = Estado.Cargando
        estado = try {
            val eventos = withContext(Dispatchers.IO) { obtenerEventos() }
            guardarEventosEnCache(context, eventos)
            Estado.Listo(eventos)
        } catch (e: IOException) {
            // Sin conexión: si hay eventos guardados se muestran con aviso.
            eventosEnCache(context)?.let { Estado.Listo(it, desdeCache = true) }
                ?: Estado.SinConexion
        }
    }

    when (val actual = estado) {
        Estado.Cargando -> Mensaje {
            CircularProgressIndicator()
            Text("Cargando eventos…")
            Text(
                "La primera vez puede tardar hasta un minuto",
                style = MaterialTheme.typography.caption3,
                color = Colores.Texto.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
            )
        }

        Estado.SinConexion -> Mensaje {
            Text("Sin conexión", fontWeight = FontWeight.Bold)
            CompactChip(onClick = { intento++ }, label = { Text("Reintentar") })
        }

        is Estado.Listo ->
            if (actual.eventos.isEmpty()) {
                Mensaje {
                    Text("No hay eventos próximos", textAlign = TextAlign.Center)
                    CompactChip(onClick = { intento++ }, label = { Text("Actualizar") })
                    CompactChip(onClick = onCuenta, label = { Text("Cuenta") })
                }
            } else {
                ListaEventos(actual.eventos, onCuenta, avisoSinConexion = actual.desdeCache)
            }
    }
}

@Composable
fun ListaEventos(
    eventos: List<Evento>,
    onCuenta: () -> Unit,
    avisoSinConexion: Boolean = false,
) {
    // ScalingLazyColumn es la lista de Wear OS: se adapta a pantallas
    // redondas y se desplaza con la corona/bisel giratorio.
    ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
        item { ListHeader { Text("Próximos eventos") } }
        if (avisoSinConexion) {
            item {
                Text(
                    "Sin conexión · mostrando eventos guardados",
                    style = MaterialTheme.typography.caption2,
                    color = Colores.Ambar,
                    textAlign = TextAlign.Center,
                )
            }
        }
        items(eventos) { evento ->
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(
                    evento.nombre,
                    color = Color(evento.color),
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${evento.fechaLegible()} · ${if (evento.esDePaga) "De paga" else "Gratis"}",
                    style = MaterialTheme.typography.caption2,
                    color = Colores.Texto.copy(alpha = 0.7f),
                )
            }
        }
        item { CompactChip(onClick = onCuenta, label = { Text("Cuenta") }) }
    }
}

// Ejecuta [alVolver] cada vez que la app regresa al frente (ON_RESUME),
// sin contar la primera composición — así la pantalla se actualiza sola
// al salir y volver del reloj, sin pasar por otra pantalla.
@Composable
fun RecargarAlVolver(alVolver: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(context) {
        var primera = true
        val observador = LifecycleEventObserver { _, evento ->
            if (evento == Lifecycle.Event.ON_RESUME) {
                if (primera) primera = false else alVolver()
            }
        }
        val ciclo = (context as? LifecycleOwner)?.lifecycle
        ciclo?.addObserver(observador)
        onDispose { ciclo?.removeObserver(observador) }
    }
}

// Contenido centrado con márgenes para que no se corte en pantallas redondas.
@Composable
fun Mensaje(contenido: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = contenido,
    )
}
