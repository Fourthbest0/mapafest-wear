package mx.mapafest.wear

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class AvisosTest {

    private val ahora: Instant = Instant.parse("2027-01-10T12:00:00Z")

    // ---- debeAvisar: aviso ~un día antes del evento ----

    @Test
    fun `aviso valido evento dentro de la ventana`() {
        // Falta 1.5 días: entre 24 y 48 horas → avisa
        assertTrue(debeAvisar(ahora.plus(36, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `aviso limite inferior exacto 24 horas`() {
        // Exactamente 24 h todavía cuenta como "un día antes"
        assertTrue(debeAvisar(ahora.plus(24, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `aviso limite superior 48 horas no avisa`() {
        // 48 h o más ya es "demasiado pronto"
        assertFalse(debeAvisar(ahora.plus(48, ChronoUnit.HOURS), ahora))
        assertFalse(debeAvisar(ahora.plus(72, ChronoUnit.HOURS), ahora))
    }

    @Test
    fun `aviso invalido evento muy pronto o ya paso`() {
        // Menos de 24 h: ya es casi el día del evento, no "un día antes"
        assertFalse(debeAvisar(ahora.plus(10, ChronoUnit.HOURS), ahora))
        assertFalse(debeAvisar(ahora.plus(1, ChronoUnit.HOURS), ahora))
        // Ya empezó: nunca se avisa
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
}
