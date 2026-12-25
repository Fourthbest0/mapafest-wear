package mx.mapafest.wear

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

// Rutas que escucha SesionWearableService en el reloj.
private const val RUTA_SESION = "/sesion"
private const val RUTA_DESVINCULAR = "/desvincular"

// Los DataItems quedan guardados en el teléfono y se entregan al reloj
// cuando vuelva a estar conectado, así que aunque ahora no haya nodo
// la orden se aplica al reconectar.

// true si hay un reloj (u otro nodo Wear) conectado en este momento.
suspend fun hayRelojConectado(context: Context): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            Wearable.getNodeClient(context).connectedNodes.await().isNotEmpty()
        }.getOrDefault(false)
    }

// Manda {token, nombre} al reloj para que guarde la sesión.
// Devuelve si el reloj estaba conectado al enviar (si no, se aplica
// al reconectar). Lanza excepción si el envío falla.
suspend fun enviarSesionAlReloj(context: Context, sesion: Sesion): Boolean {
    val conectado = hayRelojConectado(context)
    val peticion = PutDataMapRequest.create(RUTA_SESION).apply {
        dataMap.putString("token", sesion.token)
        dataMap.putString("nombre", sesion.nombre)
    }.asPutDataRequest()
    withContext(Dispatchers.IO) {
        Wearable.getDataClient(context).putDataItem(peticion).await()
    }
    return conectado
}

// Manda la orden de desvincular: el reloj borra su sesión y cancela
// los avisos. El celular conserva su propia sesión.
suspend fun desvincularReloj(context: Context): Boolean {
    val conectado = hayRelojConectado(context)
    val peticion = PutDataMapRequest.create(RUTA_DESVINCULAR).asPutDataRequest()
    withContext(Dispatchers.IO) {
        Wearable.getDataClient(context).putDataItem(peticion).await()
    }
    return conectado
}
