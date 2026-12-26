package mx.mapafest.wear

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.time.Instant

// Orden "Ver en el reloj" recibida por Data Layer. Además del id
// llegan nombre/fecha/categoría para que el detalle funcione sin
// internet y para eventos fuera del top 5 de /api/eventos/reloj.
data class EventoEntrante(
    val id: Int,
    val nombre: String,
    val fechaInicio: Instant?,
    val categoria: String,
)

private const val PREFS_EVENTO = "evento_pendiente"

// true mientras MainActivity está en primer plano: el servicio usa
// esto para decidir entre navegar al detalle o mandar notificación.
object AppAbierta {
    @Volatile var activa = false
}

// Cuando el servicio guarda un evento nuevo sube la versión y la
// pantalla abierta compone el detalle sola. Las prefs guardan el
// evento para que también lo encuentre la notificación (que llega
// sin extras de datos) y para sobrevivir a que el proceso muera.
object EventoParaVer {
    private val _version = MutableStateFlow(0)
    val version = _version

    fun notificar() {
        _version.value++
    }

    fun guardar(context: Context, evento: EventoEntrante) {
        context.getSharedPreferences(PREFS_EVENTO, Context.MODE_PRIVATE).edit()
            .putInt("id", evento.id)
            .putString("nombre", evento.nombre)
            .putLong("fecha_ms", evento.fechaInicio?.toEpochMilli() ?: 0L)
            .putString("categoria", evento.categoria)
            .apply()
    }

    fun pendiente(context: Context): EventoEntrante? {
        val prefs = context.getSharedPreferences(PREFS_EVENTO, Context.MODE_PRIVATE)
        val id = prefs.getInt("id", -1)
        if (id < 0) return null
        val ms = prefs.getLong("fecha_ms", 0L)
        return EventoEntrante(
            id = id,
            nombre = prefs.getString("nombre", "") ?: "",
            fechaInicio = if (ms > 0) Instant.ofEpochMilli(ms) else null,
            categoria = prefs.getString("categoria", "gratuito") ?: "gratuito",
        )
    }
}

// Arma el Evento del detalle: usa lo que mandó el cel; si faltan
// datos (una orden vieja con solo id), busca en /api/eventos/reloj y
// luego en el cache offline. Null = no se encontró.
fun eventoParaDetalle(context: Context): Evento? {
    val pendiente = EventoParaVer.pendiente(context) ?: return null
    val fecha = pendiente.fechaInicio
    if (pendiente.nombre.isNotBlank() && fecha != null) {
        return Evento(pendiente.id, pendiente.nombre, fecha, pendiente.categoria)
    }
    try {
        obtenerEventos().find { it.id == pendiente.id }?.let { return it }
    } catch (e: IOException) {
        // Sin red: se intenta con el cache guardado.
    }
    return eventosEnCache(context)?.find { it.id == pendiente.id }
}
