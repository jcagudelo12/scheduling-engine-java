package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import sched.sdk.aplicacion.IntervaloAdaptable.Politica;
import sched.sdk.aplicacion.SincronizadorTest.EstadoFalso;
import sched.sdk.aplicacion.SincronizadorTest.FuenteFalsa;
import sched.sdk.aplicacion.SincronizadorTest.MotorFalso;
import sched.sdk.dominio.FotoCatalogo;

/** El intervalo adaptable dentro del ciclo real, con un reloj simulado que avanza en milisegundos (sin esperas reales). */
class SincronizadorIntervaloTest {

    /** Reloj que avanza al dormir y al "leer"; anota cada espera. */
    static final class RelojMs implements Reloj {
        Instant ahora = Instant.EPOCH;
        final List<Long> esperasMs = new ArrayList<>();

        @Override
        public Instant ahora() {
            return ahora;
        }

        @Override
        public void dormir(Duration d) {
            esperasMs.add(d.toMillis());
            ahora = ahora.plus(d);
        }
    }

    /** Anota intervalo, cambios y protección. */
    static final class Registro implements Metricas {
        final List<Long> intervalos = new ArrayList<>();
        int bajas;
        int subidas;
        int protegidos;

        @Override
        public void intervalo(long ms) {
            intervalos.add(ms);
        }

        @Override
        public void cambioDeIntervalo(boolean baja) {
            if (baja) {
                bajas++;
            } else {
                subidas++;
            }
        }

        @Override
        public void intervaloProtegido() {
            protegidos++;
        }
    }

    /** Una base que a partir de ciertos ciclos cambia un cupo, y cuya lectura tarda lo que diga {@code lecturaMs}. */
    static class FuenteGuionada extends FuenteFalsa {
        final RelojMs reloj;
        final java.util.function.IntPredicate hayCambioEnElCiclo;
        final java.util.function.IntToLongFunction lecturaMs;
        int ciclo;
        int libres = 10;

        FuenteGuionada(RelojMs reloj, java.util.function.IntPredicate hayCambio, java.util.function.IntToLongFunction lecturaMs) {
            this.reloj = reloj;
            this.hayCambioEnElCiclo = hayCambio;
            this.lecturaMs = lecturaMs;
            actual = foto();
        }

        FotoCatalogo foto() {
            return SincronizadorTest.foto(SincronizadorTest.grupo("A", libres));
        }

        @Override
        public FotoCatalogo leer() throws FuenteNoDisponible {
            ciclo++;
            reloj.ahora = reloj.ahora.plusMillis(lecturaMs.applyAsLong(ciclo));
            if (hayCambioEnElCiclo.test(ciclo)) {
                libres--;
                actual = foto();
            }
            return actual;
        }
    }

    /** Corre {@code ciclos} ciclos completos y devuelve las esperas. */
    private static Registro correr(Politica politica, RelojMs reloj, FuenteGuionada fuente, int ciclos) {
        Registro registro = new Registro();
        AtomicBoolean detenido = new AtomicBoolean();
        RelojMs conParada = reloj;
        Sincronizador sync = new Sincronizador(fuente, new MotorFalso(), new EstadoFalso(), new Reloj() {
            @Override
            public Instant ahora() {
                return conParada.ahora();
            }

            @Override
            public void dormir(Duration d) {
                conParada.dormir(d);
                if (conParada.esperasMs.size() >= ciclos) {
                    detenido.set(true);
                }
            }
        }, new Sincronizador.Parametros(politica, Duration.ofSeconds(10), Duration.ofSeconds(30)), detenido::get, registro);
        sync.ejecutar();
        return registro;
    }

    @Test
    void sinCambiosElIntervaloSubeHastaElMaximoYUnCambioLoBajaAlMinimo() {
        RelojMs reloj = new RelojMs();
        FuenteGuionada fuente = new FuenteGuionada(reloj, ciclo -> ciclo == 14, ciclo -> 3); // el ciclo 1 es la carga del arranque
        Registro r = correr(Politica.entre(Duration.ofMillis(500), Duration.ofSeconds(2)), reloj, fuente, 16);
        assertEquals(List.of(500L, 500L, 750L, 750L, 750L, 1125L, 1125L, 1125L, 1688L, 1688L, 1688L, 2000L,
                500L, 500L, 500L, 750L), reloj.esperasMs);
        assertEquals(reloj.esperasMs, r.intervalos);
        assertEquals(1, r.bajas);
        assertEquals(5, r.subidas, "750, 1125, 1688, 2000 y otra vez 750");
        assertEquals(0, r.protegidos);
    }

    @Test
    void conIntervaloFijoNuncaCambiaNiInformaCambios() {
        RelojMs reloj = new RelojMs();
        FuenteGuionada fuente = new FuenteGuionada(reloj, ciclo -> ciclo % 4 == 0, ciclo -> 3);
        Registro r = correr(Politica.fija(Duration.ofMillis(2000)), reloj, fuente, 12);
        assertEquals(List.of(2000L), reloj.esperasMs.stream().distinct().toList());
        assertEquals(0, r.bajas + r.subidas);
    }

    @Test
    void conLaBaseLentaElIntervaloNoBajaDeCincoVecesLaLecturaYSeRegistra() {
        RelojMs reloj = new RelojMs();
        // Cada lectura tarda 400 ms y hay cambios en todos los ciclos: la política pediría 500 ms, pero el piso es 2000 ms.
        FuenteGuionada fuente = new FuenteGuionada(reloj, ciclo -> true, ciclo -> 400);
        Registro r = correr(Politica.entre(Duration.ofMillis(500), Duration.ofSeconds(2)), reloj, fuente, 6);
        assertEquals(List.of(2000L), reloj.esperasMs.stream().distinct().toList());
        assertEquals(6, r.protegidos);
    }

    @Test
    void laProteccionSeSueltaCuandoLaBaseSeRecupera() {
        RelojMs reloj = new RelojMs();
        FuenteGuionada fuente = new FuenteGuionada(reloj, ciclo -> true, ciclo -> ciclo <= 3 ? 300 : 5);
        Registro r = correr(Politica.entre(Duration.ofMillis(500), Duration.ofSeconds(2)), reloj, fuente, 5);
        assertEquals(List.of(1500L, 1500L, 500L, 500L, 500L), reloj.esperasMs);
        assertEquals(2, r.protegidos);
        assertEquals(1, r.bajas, "de 1500 a 500");
        assertTrue(r.subidas == 0);
    }

    @Test
    void unaLecturaQueFallaCuentaComoCicloSinCambiosYNoRompeLaPolitica() {
        RelojMs reloj = new RelojMs();
        FuenteGuionada fuente = new FuenteGuionada(reloj, ciclo -> false, ciclo -> 3) {
            @Override
            public FotoCatalogo leer() throws FuenteNoDisponible {
                if (ciclo == 1) {
                    ciclo++;
                    throw new FuenteNoDisponible("caída", null);
                }
                return super.leer();
            }
        };
        correr(Politica.entre(Duration.ofMillis(500), Duration.ofSeconds(2)), reloj, fuente, 4);
        assertEquals(List.of(500L, 500L, 750L, 750L), reloj.esperasMs);
    }
}
