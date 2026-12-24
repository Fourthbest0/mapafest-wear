package mx.mapafest.wear

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class AvisosTest {

    private val ahora: Instant = Instant.parse("2027-01-10T12:00:00Z")

    // ---- etapaAviso: hasta dos avisos por favorito (48 h y 24 h) ----

    @Test
    fun `etapa 48 cuando faltan entre 24 y 48 horas`() {
        assertEquals(48, etapaAviso(ahora.plus(36, ChronoUnit.HOURS), ahora))
        assertEquals(48, etapaAviso(ahora.plus(47, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `etapa 24 cuando faltan menos de 24 horas`() {
        assertEquals(24, etapaAviso(ahora.plus(23, ChronoUnit.HOURS), ahora))
        assertEquals(24, etapaAviso(ahora.plus(10, ChronoUnit.HOURS), ahora))
        assertEquals(24, etapaAviso(ahora.plus(1, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `etapa 24 si el evento empieza justo ahora`() {
        // "Aún no empieza" incluye el instante exacto de inicio
        assertEquals(24, etapaAviso(ahora, ahora))
    }

    @Test
    fun `limites exactos de la ventana`() {
        // Exactamente 24 h todavía es etapa 48 (no es *menos* de 24 h);
        // exactamente 48 h queda fuera
        assertEquals(48, etapaAviso(ahora.plus(24, ChronoUnit.HOURS), ahora))
        assertEquals(24, etapaAviso(ahora.plus(24, ChronoUnit.HOURS).minus(1, ChronoUnit.MINUTES), ahora))
        assertNull(etapaAviso(ahora.plus(48, ChronoUnit.HOURS), ahora))
        assertNull(etapaAviso(ahora.plus(72, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `sin etapa si el evento ya empezo`() {
        // Ya empezó (aunque sea hace un minuto): no hay aviso pendiente
        assertNull(etapaAviso(ahora.minus(1, ChronoUnit.MINUTES), ahora))
        assertNull(etapaAviso(ahora.minus(1, ChronoUnit.HOURS), ahora))
        assertNull(etapaAviso(ahora.minus(30, ChronoUnit.DAYS), ahora))
    }

    // ---- debePedirResena: calificación un día después ----

    @Test
    fun `resena valida evento terminado hace dia y medio`() {
        // Terminó hace 36 h → entre 24 y 48 h después → pide calificar
        assertTrue(debePedirResena(ahora.minus(36, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `resena limite inferior exacto 24 horas`() {
        assertTrue(debePedirResena(ahora.minus(24, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `resena limite superior 48 horas no pide`() {
        assertFalse(debePedirResena(ahora.minus(48, ChronoUnit.HOURS), ahora))
        assertFalse(debePedirResena(ahora.minus(96, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `resena invalida evento que no ha terminado o recien paso`() {
        // Todavía no termina / está por empezar → no se puede calificar
        assertFalse(debePedirResena(ahora.plus(5, ChronoUnit.HOURS), ahora))
        assertFalse(debePedirResena(ahora, ahora))
        // Terminó hace menos de 24 h → todavía es pronto para pedir reseña
        assertFalse(debePedirResena(ahora.minus(10, ChronoUnit.HOURS), ahora))
    }

    // ---- parsearFavoritos: lectura del JSON de /api/favoritos ----

    @Test
    fun `favorito sin fecha_fin parsea null sin tronar`() {
        // Bug real: optString sobre null devolvía "null" y
        // Instant.parse("null") lanzaba excepción → Worker FAILURE.
        val arreglo = JSONArray(
            """[{"id":7,"nombre":"Noche de Sonido",
                "fecha_inicio":"2027-01-11T20:00:00Z","fecha_fin":null}]"""
        )
        val favorito = parsearFavoritos(arreglo).single()
        assertEquals(7, favorito.id)
        assertEquals("Noche de Sonido", favorito.nombre)
        assertEquals(Instant.parse("2027-01-11T20:00:00Z"), favorito.fechaInicio)
        assertNull(favorito.fechaFin)
    }

    @Test
    fun `favorito con fecha_fin la parsea`() {
        val arreglo = JSONArray(
            """[{"id":8,"nombre":"Festival",
                "fecha_inicio":"2027-01-11T20:00:00Z",
                "fecha_fin":"2027-01-12T02:00:00Z"}]"""
        )
        val favorito = parsearFavoritos(arreglo).single()
        assertEquals(Instant.parse("2027-01-12T02:00:00Z"), favorito.fechaFin)
    }
}
