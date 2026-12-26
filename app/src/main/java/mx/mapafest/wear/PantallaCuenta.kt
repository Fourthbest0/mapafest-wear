package mx.mapafest.wear

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

// Si el reloj no está vinculado: campo para el código y botón Vincular.
// Si ya está vinculado: el nombre de la cuenta y botón Desvincular.
@Composable
fun PantallaCuenta(onVolver: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var nombre by remember { mutableStateOf(nombreVinculado(context)) }
    var codigo by remember { mutableStateOf("") }
    var enviando by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Cambia al responder el diálogo de permiso para re-componer el aviso.
    var permisoEstado by remember { mutableIntStateOf(0) }
    val launcherPermiso = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permisoEstado++ }

    BackHandler(onBack = onVolver)

    // areNotificationsEnabled cubre permiso negado (Android 13+) y
    // notificaciones apagadas en ajustes; canalNotificacionesApagado
    // cubre el caso de canal específico apagado (la app "puede"
    // notificar pero este canal no).
    val avisosActivos = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        canalNotificacionesApagado(context) == null
    // permisoEstado se lee para que la pantalla se actualice al responder.
    val refrescoPermiso = permisoEstado
    // Y también al volver a la app: si el usuario tocó los avisos en
    // Ajustes, el aviso "Avisos desactivados" desaparece solo; y si el
    // celular vinculó el reloj por Data Layer mientras estábamos aquí,
    // la pantalla cambia a "Vinculado como …" sin re-entrar.
    RecargarAlVolver {
        permisoEstado++
        nombre = nombreVinculado(context)
    }

    // Si el celular vincula o desvincula por Data Layer con esta
    // pantalla abierta, se refresca sola sin esperar un ON_RESUME.
    val versionVinculacion by CambiosVinculacion.version.collectAsState()
    LaunchedEffect(versionVinculacion) {
        nombre = nombreVinculado(context)
    }

    // Abre los ajustes del canal exacto si se pudo identificar, y como
    // destino final la ficha de la app (ACTION_APPLICATION_DETAILS_
    // SETTINGS). En WearOS el menú general de notificaciones no sirve:
    // siempre termina en la ficha de MapaFest.
    fun abrirAjustesNotificaciones(canalId: String?) {
        val intents = buildList {
            if (canalId != null) {
                add(
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, canalId)
                )
            }
            add(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            )
        }
        for (intent in intents) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }

    // Decide qué hacer al tocar "Activar avisos":
    // 1. Canal apagado → ajustes de ese canal.
    // 2. Permiso aún pedible → diálogo del sistema.
    // 3. Ya denegado o apagado en Ajustes → ajustes de la app.
    fun activarAvisos() {
        val canalApagado = canalNotificacionesApagado(context)
        if (canalApagado != null) {
            abrirAjustesNotificaciones(canalApagado)
            return
        }
        val actividad = context as? android.app.Activity
        val puedePedirDeNuevo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            actividad != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(
                actividad, Manifest.permission.POST_NOTIFICATIONS
            )
        if (puedePedirDeNuevo) {
            launcherPermiso.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            abrirAjustesNotificaciones(null)
        }
    }

    ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
        val vinculadoComo = nombre
        if (vinculadoComo != null) {
            item { ListHeader { Text("Cuenta") } }
            item { Text("Vinculado como $vinculadoComo", color = Colores.Texto, textAlign = TextAlign.Center) }
            item {
                CompactChip(
                    onClick = { desvincular(context); nombre = null },
                    label = { Text("Desvincular") },
                )
            }
        } else {
            item { ListHeader { Text("Vincular cuenta") } }
            if (sesionExpirada(context)) {
                item {
                    Text(
                        "Tu sesión anterior expiró. Vincula tu cuenta otra vez.",
                        color = Colores.Ambar,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            item {
                Text(
                    "Escribe el código que aparece en tu Perfil de MapaFest",
                    style = MaterialTheme.typography.caption2,
                    color = Colores.Texto.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                )
            }
            item {
                // Al tocarlo se abre el teclado numérico del reloj.
                BasicTextField(
                    value = codigo,
                    onValueChange = { nuevo -> codigo = nuevo.filter { it.isDigit() }.take(6) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = TextStyle(
                        color = Colores.Texto,
                        fontSize = 20.sp,
                        letterSpacing = 4.sp,
                        textAlign = TextAlign.Center,
                    ),
                    cursorBrush = SolidColor(Colores.Texto),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Colores.Texto.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .padding(8.dp),
                )
            }
            item {
                if (enviando) {
                    CircularProgressIndicator()
                } else {
                    CompactChip(
                        enabled = codigo.length == 6,
                        onClick = {
                            scope.launch {
                                enviando = true
                                error = null
                                try {
                                    val vinculacion = withContext(Dispatchers.IO) { canjearCodigo(codigo) }
                                    guardarVinculacion(context, vinculacion)
                                    limpiarSesionExpirada(context)
                                    // Revisa favoritos ya: si el usuario
                                    // marcó algo "para mañana", el aviso
                                    // puede salir en esta misma sesión.
                                    revisarAvisosAhora(context)
                                    nombre = vinculacion.nombre
                                    codigo = ""
                                } catch (e: CodigoRechazadoException) {
                                    error = e.message
                                } catch (e: IOException) {
                                    error = "Sin conexión"
                                } finally {
                                    enviando = false
                                }
                            }
                        },
                        label = { Text("Vincular") },
                    )
                }
            }
            error?.let { mensaje ->
                item { Text(mensaje, color = Color(0xFFFF6B6B), textAlign = TextAlign.Center) }
            }
        }
        if (!avisosActivos) {
            item {
                Text(
                    "Avisos desactivados: actívalos para recibir recordatorios",
                    color = Colores.Ambar,
                    textAlign = TextAlign.Center,
                )
            }
            item {
                CompactChip(
                    onClick = { activarAvisos() },
                    label = { Text("Activar avisos") },
                )
            }
            item {
                Text(
                    "Entra a Notifications y activa todo",
                    style = MaterialTheme.typography.caption2,
                    color = Colores.Texto.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                )
            }
        }
        item {
            CompactChip(onClick = { enviarAvisoPrueba(context) }, label = { Text("Probar aviso") })
        }
        item { CompactChip(onClick = onVolver, label = { Text("Volver") }) }
    }
}
