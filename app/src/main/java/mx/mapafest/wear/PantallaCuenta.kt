package mx.mapafest.wear

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

    BackHandler(onBack = onVolver)

    ScalingLazyColumn(modifier = Modifier.fillMaxSize()) {
        val vinculadoComo = nombre
        if (vinculadoComo != null) {
            item { ListHeader { Text("Cuenta") } }
            item { Text("Vinculado como $vinculadoComo", textAlign = TextAlign.Center) }
            item {
                CompactChip(
                    onClick = { desvincular(context); nombre = null },
                    label = { Text("Desvincular") },
                )
            }
        } else {
            item { ListHeader { Text("Vincular cuenta") } }
            item {
                Text(
                    "Escribe el código que aparece en tu Perfil de MapaFest",
                    style = MaterialTheme.typography.caption2,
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
                        color = Color.White,
                        fontSize = 20.sp,
                        letterSpacing = 4.sp,
                        textAlign = TextAlign.Center,
                    ),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color.Gray, RoundedCornerShape(8.dp))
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
        item {
            CompactChip(onClick = { enviarAvisoPrueba(context) }, label = { Text("Probar aviso") })
        }
        item { CompactChip(onClick = onVolver, label = { Text("Volver") }) }
    }
}
