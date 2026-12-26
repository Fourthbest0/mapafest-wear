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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

// Tema oscuro con la paleta MapaFest para que campos y textos de
// Material3 (login, botones) se vean sobre el fondo #14121F.
private fun esquemaOscuro() = darkColorScheme(
    primary = Colores.Ambar,
    onPrimary = Colores.Fondo,
    background = Colores.Fondo,
    onBackground = Colores.Texto,
    surface = Colores.Fondo,
    onSurface = Colores.Texto,
    surfaceVariant = Colores.Fondo,
    onSurfaceVariant = Colores.Texto.copy(alpha = 0.7f),
    outline = Colores.Texto.copy(alpha = 0.4f),
)

// Los tres estados posibles de la lista de eventos.
sealed interface Estado {
    data object Cargando : Estado
    data class Listo(val eventos: List<EventoMovil>, val desdeCache: Boolean = false) : Estado
    data object SinConexion : Estado
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Sesión guardada de un login anterior (si no venció).
        var sesion by mutableStateOf(sesionGuardada(this))
        var avisoExpirada by mutableStateOf(false)
        setContent {
            // Tema oscuro con la paleta MapaFest: sin esto los textos y
            // campos del login salían con colores de tema claro.
            MaterialTheme(colorScheme = esquemaOscuro()) {
                // safeDrawingPadding evita que el título se empate con
                // la barra de estado en todas las pantallas.
                Box(Modifier.fillMaxSize().background(Colores.Fondo).safeDrawingPadding()) {
                    val actual = sesion
                    if (actual == null) {
                        PantallaLogin(
                            avisoExpirada = avisoExpirada,
                            onEntrar = {
                                sesion = it
                                avisoExpirada = false
                            },
                        )
                    } else {
                        PantallaPrincipal(
                            sesion = actual,
                            onSesionExpirada = {
                                borrarSesion(this@MainActivity)
                                sesion = null
                                avisoExpirada = true
                            },
                            onSalir = {
                                borrarSesion(this@MainActivity)
                                sesion = null
                            },
                        )
                    }
                }
            }
        }
    }
}

// ---------- Login ----------

@Composable
fun PantallaLogin(avisoExpirada: Boolean, onEntrar: (Sesion) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var enviando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("MapaFest", color = Colores.Texto, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Inicia sesión con tu cuenta", color = Colores.Texto.copy(alpha = 0.7f), fontSize = 14.sp)
        if (avisoExpirada) {
            Text(
                "Tu sesión expiró. Inicia sesión de nuevo.",
                color = Colores.Ambar,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
        }
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Correo") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Contraseña") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        if (enviando) {
            CircularProgressIndicator()
        } else {
            Button(
                onClick = {
                    scope.launch {
                        enviando = true
                        error = null
                        try {
                            val sesion = withContext(Dispatchers.IO) {
                                iniciarSesion(email, password)
                            }
                            guardarSesion(context, sesion)
                            onEntrar(sesion)
                        } catch (e: CredencialesInvalidasException) {
                            error = e.message
                        } catch (e: IOException) {
                            error = "Sin conexión"
                        } finally {
                            enviando = false
                        }
                    }
                },
                enabled = email.isNotBlank() && password.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = Colores.Ambar),
            ) {
                Text("Entrar", color = Colores.Fondo)
            }
        }
        error?.let {
            Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

// ---------- App con sesión: eventos + favoritos ----------

@Composable
fun PantallaPrincipal(
    sesion: Sesion,
    onSesionExpirada: () -> Unit,
    onSalir: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detalle by remember { mutableStateOf<EventoMovil?>(null) }
    var favoritos by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var cargandoFavs by remember { mutableStateOf(true) }
    var pestana by remember { mutableStateOf("eventos") }

    // Carga los ids de favoritos del usuario al entrar.
    LaunchedEffect(sesion.token) {
        cargandoFavs = true
        favoritos = try {
            withContext(Dispatchers.IO) { idsFavoritos(sesion.token) }
        } catch (e: TokenExpiradoException) {
            onSesionExpirada()
            emptySet()
        } catch (e: IOException) {
            emptySet() // sin internet: la lista de eventos usa su cache
        } finally {
            cargandoFavs = false
        }
    }

    // Marca o quita un favorito; actualiza el set local al confirmar.
    fun alternarFavorito(evento: EventoMovil) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (evento.id in favoritos) {
                        quitarFavorito(sesion.token, evento.id)
                    } else {
                        agregarFavorito(sesion.token, evento.id)
                    }
                }
                favoritos = if (evento.id in favoritos) {
                    favoritos - evento.id
                } else {
                    favoritos + evento.id
                }
            } catch (e: TokenExpiradoException) {
                onSesionExpirada()
            } catch (e: IOException) {
                // Sin conexión: el corazón simplemente no cambia.
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Colores.Fondo)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                detalle != null -> PantallaDetalle(
                    evento = detalle!!,
                    esFavorito = detalle!!.id in favoritos,
                    onVolver = { detalle = null },
                    onFavorito = { alternarFavorito(detalle!!) },
                )
                pestana == "cuenta" -> PantallaCuenta(
                    sesion = sesion,
                    onSesionExpirada = onSesionExpirada,
                    onCerrarSesion = onSalir,
                )
                else -> PantallaEventos(
                    favoritos = favoritos,
                    cargandoFavs = cargandoFavs,
                    nombreUsuario = sesion.nombre,
                    onEvento = { detalle = it },
                    onFavorito = { alternarFavorito(it) },
                )
            }
        }
        NavigationBar(containerColor = Colores.Fondo) {
            NavigationBarItem(
                selected = pestana == "eventos" && detalle == null,
                onClick = { pestana = "eventos"; detalle = null },
                icon = {},
                label = { Text("Eventos", fontSize = 12.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Colores.Ambar,
                    selectedTextColor = Colores.Ambar,
                    indicatorColor = Colores.Ambar.copy(alpha = 0.15f),
                    unselectedIconColor = Colores.Texto.copy(alpha = 0.6f),
                    unselectedTextColor = Colores.Texto.copy(alpha = 0.6f),
                ),
            )
            NavigationBarItem(
                selected = pestana == "cuenta",
                onClick = { pestana = "cuenta"; detalle = null },
                icon = {},
                label = { Text("Mi cuenta", fontSize = 12.sp) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Colores.Ambar,
                    selectedTextColor = Colores.Ambar,
                    indicatorColor = Colores.Ambar.copy(alpha = 0.15f),
                    unselectedIconColor = Colores.Texto.copy(alpha = 0.6f),
                    unselectedTextColor = Colores.Texto.copy(alpha = 0.6f),
                ),
            )
        }
    }
}

@Composable
fun PantallaEventos(
    favoritos: Set<Int>,
    cargandoFavs: Boolean,
    nombreUsuario: String,
    onEvento: (EventoMovil) -> Unit,
    onFavorito: (EventoMovil) -> Unit,
) {
    val context = LocalContext.current
    var estado by remember { mutableStateOf<Estado>(Estado.Cargando) }
    var intento by remember { mutableIntStateOf(0) }
    var soloFavoritos by remember { mutableStateOf(false) }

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

        is Estado.Listo -> {
            val visibles = if (soloFavoritos) {
                actual.eventos.filter { it.id in favoritos }
            } else {
                actual.eventos
            }
            when {
                visibles.isEmpty() && soloFavoritos -> Mensaje {
                    Text(
                        if (cargandoFavs) "Cargando favoritos…"
                        else "No tienes favoritos todavía",
                        color = Colores.Texto,
                    )
                    BotonAccion("Ver todos") { soloFavoritos = false }
                }
                visibles.isEmpty() -> Mensaje {
                    Text("No hay eventos próximos", color = Colores.Texto)
                    BotonAccion("Actualizar") { intento++ }
                }
                else -> ListaEventos(
                    eventos = visibles,
                    desdeCache = actual.desdeCache,
                    favoritos = favoritos,
                    nombreUsuario = nombreUsuario,
                    soloFavoritos = soloFavoritos,
                    onEvento = onEvento,
                    onFavorito = onFavorito,
                    onAlternarFiltro = { soloFavoritos = !soloFavoritos },
                    onActualizar = { intento++ },
                )
            }
        }
    }
}

@Composable
fun ListaEventos(
    eventos: List<EventoMovil>,
    desdeCache: Boolean,
    favoritos: Set<Int>,
    nombreUsuario: String,
    soloFavoritos: Boolean,
    onEvento: (EventoMovil) -> Unit,
    onFavorito: (EventoMovil) -> Unit,
    onAlternarFiltro: () -> Unit,
    onActualizar: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        "Próximos eventos",
                        color = Colores.Texto,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Hola, $nombreUsuario",
                        color = Colores.Texto.copy(alpha = 0.6f),
                        fontSize = 12.sp,
                    )
                }
                Row {
                    TextButton(onClick = onAlternarFiltro) {
                        Text(
                            if (soloFavoritos) "Todos" else "Favoritos",
                            color = Colores.Ambar,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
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
            TarjetaEvento(
                evento = evento,
                esFavorito = evento.id in favoritos,
                onClick = { onEvento(evento) },
                onFavorito = { onFavorito(evento) },
            )
        }
        item {
            BotonAccion("Actualizar", onClick = onActualizar)
            androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 16.dp))
        }
    }
}

@Composable
fun TarjetaEvento(
    evento: EventoMovil,
    esFavorito: Boolean,
    onClick: () -> Unit,
    onFavorito: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, evento.color.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = Colores.Fondo,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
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
            // Corazón de favorito: no abre el detalle, solo alterna.
            Text(
                if (esFavorito) "♥" else "♡",
                color = if (esFavorito) Colores.Ambar else Colores.Texto.copy(alpha = 0.4f),
                fontSize = 22.sp,
                modifier = Modifier
                    .clickable(onClick = onFavorito)
                    .padding(8.dp),
            )
        }
    }
}

@Composable
fun PantallaDetalle(
    evento: EventoMovil,
    esFavorito: Boolean,
    onVolver: () -> Unit,
    onFavorito: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mostrarReporte by remember { mutableStateOf(false) }
    var motivo by remember { mutableStateOf("") }
    var comentario by remember { mutableStateOf("") }
    var enviandoReporte by remember { mutableStateOf(false) }
    var reporteOk by remember { mutableStateOf(false) }
    var reporteError by remember { mutableStateOf<String?>(null) }
    var enviandoReloj by remember { mutableStateOf(false) }
    var avisoReloj by remember { mutableStateOf<String?>(null) }

    fun enviarReporte() {
        scope.launch {
            enviandoReporte = true
            reporteError = null
            try {
                withContext(Dispatchers.IO) {
                    reportarEvento(context, evento, motivo, comentario)
                }
                reporteOk = true
                mostrarReporte = false
            } catch (e: IOException) {
                reporteError = "No se pudo enviar el reporte"
            } finally {
                enviandoReporte = false
            }
        }
    }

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
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onFavorito,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (esFavorito) Colores.Ambar else Colores.Texto.copy(alpha = 0.2f)
                ),
            ) {
                Text(
                    if (esFavorito) "♥ Favorito" else "♡ Agregar a favoritos",
                    color = if (esFavorito) Colores.Fondo else Colores.Texto,
                    fontSize = 13.sp,
                )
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
                    Text("Comprar boletos", color = Colores.Fondo, fontSize = 13.sp)
                }
            }
        }
        Button(
            onClick = {
                scope.launch {
                    enviandoReloj = true
                    avisoReloj = null
                    try {
                        val conectado = enviarVerEnReloj(context, evento)
                        avisoReloj = if (conectado) {
                            "Enviado al reloj"
                        } else {
                            "Reloj no detectado; se aplicará al reconectar"
                        }
                    } catch (e: Exception) {
                        avisoReloj = "No se pudo enviar al reloj"
                    } finally {
                        enviandoReloj = false
                    }
                }
            },
            enabled = !enviandoReloj,
            colors = ButtonDefaults.buttonColors(containerColor = Colores.Gratis),
        ) {
            Text(
                if (enviandoReloj) "Enviando…" else "Ver en el reloj",
                color = Colores.Fondo,
                fontSize = 13.sp,
            )
        }
        avisoReloj?.let {
            Text(it, color = Colores.Ambar, fontSize = 13.sp)
        }
        if (reporteOk) {
            Text(
                "Reporte enviado. Gracias.",
                color = Colores.Ambar,
                fontSize = 13.sp,
            )
        }
        TextButton(onClick = { mostrarReporte = !mostrarReporte }) {
            Text(
                if (mostrarReporte) "Cancelar reporte" else "Reportar evento",
                color = Colores.Texto.copy(alpha = 0.7f),
                fontSize = 13.sp,
            )
        }
        if (mostrarReporte) {
            OutlinedTextField(
                value = motivo,
                onValueChange = { motivo = it.take(100) },
                label = { Text("Motivo") },
                placeholder = { Text("Ej. fecha incorrecta, ya no existe…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = comentario,
                onValueChange = { comentario = it.take(500) },
                label = { Text("Comentario (opcional)") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            if (enviandoReporte) {
                CircularProgressIndicator()
            } else {
                Button(
                    onClick = { enviarReporte() },
                    enabled = motivo.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Colores.Ambar),
                ) {
                    Text("Enviar reporte", color = Colores.Fondo)
                }
            }
            reporteError?.let {
                Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp)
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
