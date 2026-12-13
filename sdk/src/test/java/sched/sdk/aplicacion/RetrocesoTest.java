package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** La espera creciente entre reintentos: 1, 2, 4... segundos hasta el tope. */
class RetrocesoTest {

    private static List<Long> segundos(Retroceso retroceso, int veces) {
        List<Long> esperas = new ArrayList<>();
        for (int i = 0; i < veces; i++) {
            esperas.add(retroceso.siguiente().toSeconds());
        }
        return esperas;
    }

    @Test
    void duplicaLaEsperaHastaElTopeYSeQuedaAhi() {
        assertEquals(List.of(1L, 2L, 4L, 8L, 16L, 30L, 30L, 30L), segundos(new Retroceso(Duration.ofSeconds(30)), 8));
    }

    @Test
    void unTopeQueNoEsPotenciaDeDosSeRespetaExacto() {
        assertEquals(List.of(1L, 2L, 4L, 5L, 5L), segundos(new Retroceso(Duration.ofSeconds(5)), 5));
    }

    @Test
    void unTopeMenorQueLaPrimeraEsperaLaRecorta() {
        Retroceso retroceso = new Retroceso(Duration.ofMillis(500));
        assertEquals(Duration.ofMillis(500), retroceso.siguiente());
        assertEquals(Duration.ofMillis(500), retroceso.siguiente());
    }

    @Test
    void reiniciarVuelveAEmpezarDesdeUnSegundo() {
        Retroceso retroceso = new Retroceso(Duration.ofSeconds(30));
        segundos(retroceso, 4);
        retroceso.reiniciar();
        assertEquals(List.of(1L, 2L, 4L), segundos(retroceso, 3));
    }
}
