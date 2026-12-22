package mx.mapafest.wear

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import kotlin.concurrent.thread

private const val VERSION_RECURSOS = "1"
private const val GRIS = 0xFFAAAAAA.toInt()
private const val BLANCO = 0xFFFFFFFF.toInt()

// Tile: la tarjeta que se ve al deslizar desde la carátula del reloj.
// Muestra el próximo evento. El sistema la vuelve a pedir cada 15 minutos.
class ProximoEventoTileService : TileService() {

    override fun onTileRequest(
        requestParams: RequestBuilders.TileRequest
    ): ListenableFuture<TileBuilders.Tile> =
        // El sistema espera un "futuro": lo completamos cuando termine la
        // petición de red, que corre en otro hilo (no puede ir en el principal).
        CallbackToFutureAdapter.getFuture { completer ->
            thread {
                val contenido = try {
                    val proximo = obtenerEventos().firstOrNull()
                    if (proximo == null) {
                        mensaje("Sin eventos próximos")
                    } else {
                        contenidoEvento(proximo)
                    }
                } catch (e: Exception) {
                    mensaje("Sin conexión\nToca para reintentar", reintentarAlTocar = true)
                }
                completer.set(crearTile(contenido))
            }
            "ProximoEventoTile"
        }

    // No usamos imágenes, así que los recursos van vacíos.
    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(ResourceBuilders.Resources.Builder().setVersion(VERSION_RECURSOS).build())
            "RecursosTile"
        }

    private fun crearTile(contenido: LayoutElementBuilders.LayoutElement): TileBuilders.Tile =
        TileBuilders.Tile.Builder()
            .setResourcesVersion(VERSION_RECURSOS)
            .setFreshnessIntervalMillis(15 * 60 * 1000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(contenido))
            .build()

    private fun contenidoEvento(evento: Evento) = centrado(
        texto("Próximo evento", GRIS, 12f),
        texto(evento.nombre, evento.color, 16f, negrita = true),
        texto(evento.fechaLegible(), BLANCO, 13f),
        texto(if (evento.esDePaga) "De paga" else "Gratis", evento.color, 12f),
    )

    private fun mensaje(texto: String, reintentarAlTocar: Boolean = false) =
        centrado(texto(texto, BLANCO, 14f), reintentarAlTocar = reintentarAlTocar)

    // Caja que ocupa toda la pantalla con los textos en columna, centrados.
    // Si reintentarAlTocar es true, tocar la Tile la vuelve a cargar (LoadAction).
    private fun centrado(
        vararg elementos: LayoutElementBuilders.LayoutElement,
        reintentarAlTocar: Boolean = false,
    ): LayoutElementBuilders.LayoutElement {
        val columna = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        elementos.forEach { columna.addContent(it) }

        val modificadores = ModifiersBuilders.Modifiers.Builder()
            .setPadding(ModifiersBuilders.Padding.Builder().setAll(dp(20f)).build())
        if (reintentarAlTocar) {
            modificadores.setClickable(
                ModifiersBuilders.Clickable.Builder()
                    .setId("reintentar")
                    .setOnClick(ActionBuilders.LoadAction.Builder().build())
                    .build()
            )
        }

        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(modificadores.build())
            .addContent(columna.build())
            .build()
    }

    private fun texto(contenido: String, color: Int, tamanoSp: Float, negrita: Boolean = false) =
        LayoutElementBuilders.Text.Builder()
            .setText(contenido)
            .setMaxLines(2)
            .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(tamanoSp))
                    .setColor(argb(color))
                    .setWeight(
                        if (negrita) LayoutElementBuilders.FONT_WEIGHT_BOLD
                        else LayoutElementBuilders.FONT_WEIGHT_NORMAL
                    )
                    .build()
            )
            .build()
}
