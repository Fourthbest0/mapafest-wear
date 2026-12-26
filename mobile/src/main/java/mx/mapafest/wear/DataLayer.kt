package mx.mapafest.wear

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG_LINK = "MapaFestLink"

// Rutas que escucha SesionWearableService en el reloj.
private const val RUTA_VINCULAR = "/vincular"
private const val RUTA_DESVINCULAR = "/desvincular"

// Los DataItems quedan guardados en el teléfono y se entregan al reloj
// cuando vuelva a estar conectado. Ojo: el código de vinculación vence
// ~5 min después de generarse, así que si el reloj tarda más en
// reconectar el canje falla y hay que generar otro desde el cel.
// Nunca se imprimen códigos ni tokens en los logs.

// true si hay un reloj (u otro nodo Wear) conectado en este momento.
suspend fun hayRelojConectado(context: Context): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            Wearable.getNodeClient(context).connectedNodes.await().isNotEmpty()
        }.getOrDefault(false)
    }

// Manda el código de 6 dígitos al reloj; él lo canjea con
// POST /api/auth/reloj/canjear y guarda su token de 30 días.
// Devuelve si el reloj estaba conectado al enviar (si no, se aplica
// al reconectar, siempre que el código siga vigente).
// Lanza excepción si el envío falla.
suspend fun enviarCodigoVinculacion(context: Context, codigo: String): Boolean {
    val conectado = hayRelojConectado(context)
    Log.d(TAG_LINK, "Enviando /vincular (reloj conectado: $conectado)")
    val peticion = PutDataMapRequest.create(RUTA_VINCULAR).apply {
        dataMap.putString("codigo", codigo)
    }.asPutDataRequest()
    try {
        withContext(Dispatchers.IO) {
            Wearable.getDataClient(context).putDataItem(peticion).await()
        }
        Log.d(TAG_LINK, "DataItem /vincular entregado a Play Services")
    } catch (e: Exception) {
        Log.e(TAG_LINK, "Falló putDataItem /vincular", e)
        throw e
    }
    return conectado
}

// Manda la orden de desvincular: el reloj borra su sesión y cancela
// los avisos. El celular conserva su propia sesión.
suspend fun desvincularReloj(context: Context): Boolean {
    val conectado = hayRelojConectado(context)
    Log.d(TAG_LINK, "Enviando /desvincular (reloj conectado: $conectado)")
    val peticion = PutDataMapRequest.create(RUTA_DESVINCULAR).asPutDataRequest()
    withContext(Dispatchers.IO) {
        Wearable.getDataClient(context).putDataItem(peticion).await()
    }
    Log.d(TAG_LINK, "DataItem /desvincular entregado a Play Services")
    return conectado
}
