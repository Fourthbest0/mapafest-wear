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

    // ---- debeAvisar: aviso cuando falta menos de 48 h y no ha empezado ----

    @Test
    fun `aviso valido evento dentro de la ventana`() {
        // Falta 1.5 días → avisa
        assertTrue(debeAvisar(ahora.plus(36, ChronoUnit.HOURS), ahora))
        // Falta 10 h (hoy) → también avisa
        assertTrue(debeAvisar(ahora.plus(10, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `aviso limite inferior evento que empieza ahora`() {
        // Exactamente ahora todavía "no ha empezado" → avisa
        assertTrue(debeAvisar(ahora, ahora))
    }

    @Test
    fun `aviso limite superior 48 horas no avisa`() {
        // 48 h o más ya es "muy lejos"
        assertFalse(debeAvisar(ahora.plus(48, ChronoUnit.HOURS), ahora))
        assertFalse(debeAvisar(ahora.plus(72, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `aviso invalido evento ya empezo`() {
        // Ya empezó (aunque sea hace un minuto): no se avisa
        assertFalse(debeAvisar(ahora.minus(1, ChronoUnit.MINUTES), ahora))
        assertFalse(debeAvisar(ahora.minus(1, ChronoUnit.HOURS), ahora))
        assertFalse(debeAvisar(ahora.minus(30, ChronoUnit.DAYS), ahora))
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
