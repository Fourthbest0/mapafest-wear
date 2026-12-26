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
private const val RUTA_VER_EVENTO = "/ver_evento"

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

// Cada orden lleva "ts" ( millis del cel) para dos cosas:
// 1. Que el DataItem siempre sea distinto → onDataChanged sí se dispare
//    (un item idéntico no genera evento; así fallaba /desvincular).
// 2. Que el reloj pueda ignorar una orden vieja si varias se aplican
//    al reconectar (guarda el mayor ts recibido en sus prefs).
// setUrgent() pide entrega prioritaria a Play Services.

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
        dataMap.putLong("ts", System.currentTimeMillis())
    }.asPutDataRequest().setUrgent()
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
    val peticion = PutDataMapRequest.create(RUTA_DESVINCULAR).apply {
        dataMap.putLong("ts", System.currentTimeMillis())
    }.asPutDataRequest().setUrgent()
    try {
        withContext(Dispatchers.IO) {
            Wearable.getDataClient(context).putDataItem(peticion).await()
        }
        Log.d(TAG_LINK, "DataItem /desvincular entregado a Play Services")
    } catch (e: Exception) {
        Log.e(TAG_LINK, "Falló putDataItem /desvincular", e)
        throw e
    }
    return conectado
}

// "Ver en el reloj": manda el id y los datos de exhibición (nombre,
// fecha, categoría) para que el detalle funcione aunque el evento no
// esté en el top 5 de /api/eventos/reloj o no haya internet.
// Mismo patrón: ts + setUrgent(); el reloj descarta órdenes viejas.
suspend fun enviarVerEnReloj(context: Context, evento: EventoMovil): Boolean {
    val conectado = hayRelojConectado(context)
    Log.d(TAG_LINK, "Enviando /ver_evento id=${evento.id} (reloj conectado: $conectado)")
    val peticion = PutDataMapRequest.create(RUTA_VER_EVENTO).apply {
        dataMap.putInt("id", evento.id)
        dataMap.putString("nombre", evento.nombre)
        dataMap.putLong("fecha_ms", evento.fechaInicio.toEpochMilli())
        dataMap.putString("categoria", evento.categoria)
        dataMap.putLong("ts", System.currentTimeMillis())
    }.asPutDataRequest().setUrgent()
    try {
        withContext(Dispatchers.IO) {
            Wearable.getDataClient(context).putDataItem(peticion).await()
        }
        Log.d(TAG_LINK, "DataItem /ver_evento entregado a Play Services")
    } catch (e: Exception) {
        Log.e(TAG_LINK, "Falló putDataItem /ver_evento", e)
        throw e
    }
    return conectado
}
