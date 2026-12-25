package mx.mapafest.wear

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// "Mi cuenta": datos de la sesión y las órdenes para el reloj
// (vincular sesión, desvincular, cerrar sesión = desvincular + salir).
@Composable
fun PantallaCuenta(
    sesion: Sesion,
    onCerrarSesion: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ocupado by remember { mutableStateOf(false) }
    var mensaje by remember { mutableStateOf<String?>(null) }

    fun correr(accion: suspend (Context) -> String, alTerminar: (() -> Unit)? = null) {
        scope.launch {
            ocupado = true
            mensaje = null
            try {
                mensaje = withContext(Dispatchers.IO) { accion(context) }
                alTerminar?.invoke()
            } catch (e: Exception) {
                mensaje = "No se pudo completar. Intenta de nuevo."
            } finally {
                ocupado = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Mi cuenta", color = Colores.Texto, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "Hola, ${sesion.nombre}",
            color = Colores.Texto.copy(alpha = 0.8f),
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Text(
            "Sesión iniciada",
            color = Colores.Ambar,
            fontSize = 12.sp,
        )
        if (ocupado) {
            CircularProgressIndicator()
        } else {
            BotonCuenta("Vincular mi reloj") {
                correr({ ctx ->
                    val conectado = enviarSesionAlReloj(ctx, sesion)
                    if (conectado) "Sesión enviada al reloj"
                    else "Reloj no detectado; se aplicará al reconectar"
                })
            }
            BotonCuenta("Desvincular reloj") {
                correr({ ctx ->
                    val conectado = desvincularReloj(ctx)
                    if (conectado) "Reloj desvinculado"
                    else "Reloj no detectado; se aplicará al reconectar"
                })
            }
            TextButton(
                onClick = {
                    correr({ ctx ->
                        desvincularReloj(ctx)
                        "Sesión cerrada"
                    }) { onCerrarSesion() }
                },
                enabled = true,
            ) {
                Text("Cerrar sesión", color = Colores.Texto.copy(alpha = 0.7f), fontSize = 14.sp)
            }
        }
        mensaje?.let {
            Text(it, color = Colores.Ambar, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun BotonCuenta(texto: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = Colores.Ambar),
    ) {
        Text(texto, color = Colores.Fondo)
    }
}
