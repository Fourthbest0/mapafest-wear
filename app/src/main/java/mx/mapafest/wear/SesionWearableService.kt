package mx.mapafest.wear

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.WearableListenerService

// Recibe órdenes del celular por Data Layer:
//   "/sesion"      → DataMap {token, nombre}: guarda la sesión del
//                    usuario (sirve para /api/favoritos y /api/resenas,
//                    igual que el token del código de respaldo).
//   "/desvincular" → borra la sesión y cancela los avisos.
// Los DataItems se sincronizan solos cuando el reloj reconecta, así que
// una orden enviada con el reloj apagado se aplica al volver.
class SesionWearableService : WearableListenerService() {

    override fun onDataChanged(events: DataEventBuffer) {
        events.use { buffer ->
            for (evento in buffer) {
                if (evento.type != DataEvent.TYPE_CHANGED) continue
                when (evento.dataItem.uri.path) {
                    "/sesion" -> recibirSesion(evento.dataItem)
                    "/desvincular" -> {
                        desvincular(this)
                        cancelarAvisos(this)
                    }
                }
            }
        }
    }

    private fun recibirSesion(item: DataItem) {
        val datos = DataMap.fromByteArray(item.data ?: return) ?: return
        val token = datos.getString("token") ?: return
        guardarVinculacion(this, Vinculacion(token, datos.getString("nombre") ?: ""))
        limpiarSesionExpirada(this)
        programarAvisos(this)
    }
}
