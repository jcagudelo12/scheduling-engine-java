package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import sched.sdk.Configuracion;
import org.junit.jupiter.api.Test;
import sched.sdk.aplicacion.IntervaloAdaptable.Decision;
import sched.sdk.aplicacion.IntervaloAdaptable.Politica;

/** La política del intervalo, sin reloj ni base: solo "hubo cambios" y "cuánto tardó la lectura". */
class IntervaloAdaptableTest {

    static final Duration RAPIDA = Duration.ofMillis(5);

    static Duration ms(long n) {
        return Duration.ofMillis(n);
    }

    static IntervaloAdaptable nuevo() {
        return new IntervaloAdaptable(new Politica(ms(500), ms(2000), 3, 1.5, 5));
    }

    @Test
    void empiezaEnElMinimo() {
        assertEquals(ms(500), nuevo().base());
    }

    @Test
    void sinCambiosSubeX1_5CadaTresCiclosVaciosHastaElMaximo() {
        IntervaloAdaptable p = nuevo();
        // 3 ciclos vacíos -> 750; otros 3 -> 1125; otros 3 -> 1688 (redondeado); otros 3 -> 2000 (tope).
        long[] esperado = {500, 500, 750, 750, 750, 1125, 1125, 1125, 1688, 1688, 1688, 2000, 2000, 2000, 2000};
        for (long e : esperado) {
            assertEquals(ms(e), p.siguiente(false, RAPIDA).intervalo());
        }
    }

    @Test
    void conElPisoPorDefectoDe200msEnReposoVuelveA2s() {
        // Los valores por defecto del SDK (Configuracion): 200 ms a 2 s; el piso bajó de 500 a 200 ms el 2026-12-13.
        IntervaloAdaptable p = new IntervaloAdaptable(new Politica(
                ms(Configuracion.INTERVALO_MIN_MS_POR_DEFECTO), ms(Configuracion.INTERVALO_MAX_MS_POR_DEFECTO), 3, 1.5, 5));
        assertEquals(ms(200), p.siguiente(true, RAPIDA).intervalo(), "con cambios espera el piso");
        long[] esperado = {200, 200, 300, 300, 300, 450, 450, 450, 675, 675, 675, 1013, 1013, 1013, 1520, 1520, 1520, 2000};
        for (long e : esperado) {
            assertEquals(ms(e), p.siguiente(false, RAPIDA).intervalo());
        }
        for (int i = 0; i < 6; i++) {
            assertEquals(ms(2000), p.siguiente(false, RAPIDA).intervalo(), "en reposo se queda en el máximo");
        }
    }

    @Test
    void unSoloCambioLoBajaAlMinimoDeGolpe() {
        IntervaloAdaptable p = nuevo();
        for (int i = 0; i < 30; i++) {
            p.siguiente(false, RAPIDA);
        }
        assertEquals(ms(2000), p.base());
        assertEquals(ms(500), p.siguiente(true, RAPIDA).intervalo());
    }

    @Test
    void unCambioReiniciaLaCuentaDeCiclosVacios() {
        IntervaloAdaptable p = nuevo();
        p.siguiente(false, RAPIDA);
        p.siguiente(false, RAPIDA);
        p.siguiente(true, RAPIDA);      // dos vacíos no cuentan: empieza de nuevo
        p.siguiente(false, RAPIDA);
        assertEquals(ms(500), p.siguiente(false, RAPIDA).intervalo());
        assertEquals(ms(750), p.siguiente(false, RAPIDA).intervalo());
    }

    @Test
    void unaRafagaConPausasCortasNoLoMandaAlMaximo() {
        IntervaloAdaptable p = nuevo();
        for (int i = 0; i < 10; i++) {
            p.siguiente(true, RAPIDA);
            p.siguiente(false, RAPIDA);
            assertEquals(ms(500), p.siguiente(false, RAPIDA).intervalo());
        }
    }

    @Test
    void intervaloFijoNuncaCambia() {
        IntervaloAdaptable p = new IntervaloAdaptable(Politica.fija(ms(2000)));
        for (int i = 0; i < 20; i++) {
            assertEquals(ms(2000), p.siguiente(i % 7 == 0, RAPIDA).intervalo());
        }
        assertTrue(Politica.fija(ms(2000)).esFija());
    }

    @Test
    void unaLecturaLentaMantieneElIntervaloPorEncimaDeUnMultiploDeLaLectura() {
        IntervaloAdaptable p = nuevo();
        // 300 ms de lectura x 5 = 1500 ms: aunque haya cambios (la política pediría 500), espera 1500.
        Decision d = p.siguiente(true, ms(300));
        assertEquals(ms(1500), d.intervalo());
        assertTrue(d.protegido());
        // Lectura rápida otra vez: vuelve a lo que pide la política.
        d = p.siguiente(true, ms(10));
        assertEquals(ms(500), d.intervalo());
        assertFalse(d.protegido());
    }

    @Test
    void conUnaBaseMuyLentaElIntervaloPuedeSuperarElMaximo() {
        Decision d = nuevo().siguiente(false, ms(1000));
        assertEquals(ms(5000), d.intervalo());
        assertTrue(d.protegido());
    }

    @Test
    void laProteccionNoSeActivaSiElPisoNoSuperaALaPolitica() {
        IntervaloAdaptable p = nuevo();
        Decision d = p.siguiente(true, ms(100));   // piso 500 = base 500: no hace falta protección
        assertEquals(ms(500), d.intervalo());
        assertFalse(d.protegido());
    }

    @Test
    void factorDeLecturaCeroDesactivaLaProteccion() {
        IntervaloAdaptable p = new IntervaloAdaptable(new Politica(ms(500), ms(2000), 3, 1.5, 0));
        Decision d = p.siguiente(true, Duration.ofSeconds(30));
        assertEquals(ms(500), d.intervalo());
        assertFalse(d.protegido());
    }

    @Test
    void sinDuracionDeLecturaNoHayProteccion() {
        assertEquals(ms(500), nuevo().siguiente(true, null).intervalo());
        assertEquals(ms(500), nuevo().siguiente(true, Duration.ZERO).intervalo());
    }

    @Test
    void siSubeSiempreAvanzaAunqueElRedondeoLoDejariaIgual() {
        IntervaloAdaptable p = new IntervaloAdaptable(new Politica(ms(1), ms(10), 1, 1.1, 0));
        assertEquals(ms(2), p.siguiente(false, null).intervalo());
        assertEquals(ms(3), p.siguiente(false, null).intervalo());
    }

    @Test
    void rechazaPoliticasInvalidas() {
        assertThrows(IllegalArgumentException.class, () -> new Politica(ms(0), ms(10), 3, 1.5, 5));
        assertThrows(IllegalArgumentException.class, () -> new Politica(ms(500), ms(100), 3, 1.5, 5));
        assertThrows(IllegalArgumentException.class, () -> new Politica(ms(100), ms(500), 0, 1.5, 5));
        assertThrows(IllegalArgumentException.class, () -> new Politica(ms(100), ms(500), 3, 1.0, 5));
        assertThrows(IllegalArgumentException.class, () -> new Politica(ms(100), ms(500), 3, 1.5, -1));
    }
}
