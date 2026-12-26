package mx.mapafest.wear

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val TAG = "SesionWearable"
private const val TAG_LINK = "MapaFestLink"
// Preferencias APARTE de cuenta_reloj: desvincular() borra todo lo
// demás, pero el último ts aplicado debe sobrevivir para que una orden
// vieja que llega después no resucite la sesión.
private const val PREFS_ORDEN = "datacapa_orden"

// Recibe órdenes del celular por Data Layer:
//   "/vincular"    → DataMap {codigo}: el celular pidió un código con
//                    la sesión del usuario (POST /api/auth/reloj/codigo,
//                    válido 5 min) y aquí se canjea con el flujo actual
//                    para obtener el token del reloj de 30 días.
//   "/desvincular" → borra la sesión y cancela los avisos.
//   "/ver_evento"  → {id, nombre, fecha_ms, categoria, ts}: guarda el
//                    evento y navega al detalle si la app está abierta,
//                    o manda notificación si no.
// Los DataItems se sincronizan solos cuando el reloj reconecta, pero si
// el código tardó más de 5 min en llegar, el canje falla y hay que
// generar uno nuevo desde el cel.
class SesionWearableService : WearableListenerService() {

    // El canje es una llamada HTTP bloqueante: corre en IO. El scope no
    // depende del ciclo de vida del servicio para no morir a la mitad.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        // Una orden "/ver_evento" más vieja que esto se descarta: si el
        // reloj estuvo apagado horas, no debe saltar un evento viejo.
        private const val MAX_EDAD_VER_EVENTO_MS = 10L * 60 * 1000
    }

    override fun onDataChanged(events: DataEventBuffer) {
        events.use { buffer ->
            for (evento in buffer) {
                if (evento.type != DataEvent.TYPE_CHANGED) continue
                val ruta = evento.dataItem.uri.path
                Log.d(TAG_LINK, "Evento Data Layer: $ruta")
                // Cada orden del cel trae "ts"; si al reconectar llegan
                // varias, solo se aplica la más reciente.
                val datos = DataMap.fromByteArray(evento.dataItem.data ?: ByteArray(0))
                if (!ordenVigente(datos)) {
                    Log.d(TAG_LINK, "Orden vieja descartada (ts <= último aplicado)")
                    continue
                }
                when (ruta) {
                    "/vincular" -> recibirCodigo(evento.dataItem, datos)
                    "/desvincular" -> {
                        desvincular(this)
                        cancelarAvisos(this)
                        CambiosVinculacion.notificar()
                        Log.d(TAG_LINK, "Sesión borrada y avisos cancelados")
                    }
                    "/ver_evento" -> recibirVerEvento(datos)
                }
            }
        }
    }

    // true si la orden es más nueva que la última aplicada. El ts es
    // del reloj del cel; ambos dispositivos sincronizan hora por red,
    // así que la comparación es válida. Items sin "ts" (versiones
    // viejas) siempre pasan.
    private fun ordenVigente(datos: DataMap?): Boolean {
        val ts = datos?.takeIf { it.containsKey("ts") }?.getLong("ts") ?: return true
        val prefs = getSharedPreferences(PREFS_ORDEN, Context.MODE_PRIVATE)
        if (ts <= prefs.getLong("ultimo_ts", Long.MIN_VALUE)) return false
        prefs.edit().putLong("ultimo_ts", ts).apply()
        return true
    }

    private fun recibirCodigo(item: DataItem, datos: DataMap?) {
        val codigo = datos?.getString("codigo") ?: return
        Log.d(TAG_LINK, "DataItem /vincular recibido; canjeando código")
        // canjearCodigo es bloqueante (HttpURLConnection): va fuera
        // del hilo principal.
        scope.launch {
            try {
                val vinculacion = canjearCodigo(codigo)
                Log.d(TAG_LINK, "Canje OK; guardando vinculación")
                guardarVinculacion(this@SesionWearableService, vinculacion)
                limpiarSesionExpirada(this@SesionWearableService)
                programarAvisos(this@SesionWearableService)
                revisarAvisosAhora(this@SesionWearableService)
                Log.d(TAG_LINK, "Vinculación guardada; avisos programados")
                CambiosVinculacion.notificar()
                avisar("Reloj vinculado: ${vinculacion.nombre}")
            } catch (e: CodigoRechazadoException) {
                Log.w(TAG_LINK, "Canje rechazado: ${e.message}")
                avisar("No se pudo vincular: ${e.message}. Genera un código nuevo en el cel.")
            } catch (e: IOException) {
                Log.w(TAG_LINK, "Canje sin conexión", e)
                avisar("Sin conexión. Si el código sigue vigente, vincula otra vez desde el cel.")
            } catch (e: Exception) {
                Log.e(TAG_LINK, "Canje falló", e)
                avisar("No se pudo vincular. Intenta de nuevo desde el cel.")
            }
        }
    }

    private fun recibirVerEvento(datos: DataMap?) {
        val id = datos?.getInt("id", -1) ?: -1
        if (id < 0) {
            Log.w(TAG_LINK, "DataItem /ver_evento sin id válido")
            return
        }
        // Orden vieja al reconectar: no saltar eventos de hace horas.
        val ts = datos?.getLong("ts", 0L) ?: 0L
        if (ts > 0 && System.currentTimeMillis() - ts > MAX_EDAD_VER_EVENTO_MS) {
            Log.d(TAG_LINK, "Orden /ver_evento vieja (hace ${
                (System.currentTimeMillis() - ts) / 60000
            } min), se descarta")
            return
        }
        val nombre = datos?.getString("nombre") ?: ""
        val fechaMs = datos?.getLong("fecha_ms", 0L) ?: 0L
        val categoria = datos?.getString("categoria") ?: "gratuito"
        EventoParaVer.guardar(
            this,
            EventoEntrante(
                id = id,
                nombre = nombre,
                fechaInicio = if (fechaMs > 0) java.time.Instant.ofEpochMilli(fechaMs) else null,
                categoria = categoria,
            )
        )
        Log.d(TAG_LINK, "Evento guardado id=$id; appAbierta=${AppAbierta.activa}")
        if (AppAbierta.activa) {
            EventoParaVer.notificar()
        } else {
            avisarVerEvento(this)
        }
    }

    private suspend fun avisar(texto: String) {
        withContext(Dispatchers.Main) {
            Toast.makeText(this@SesionWearableService, texto, Toast.LENGTH_LONG).show()
        }
    }
}
