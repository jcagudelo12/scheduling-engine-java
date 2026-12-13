package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.sdk.aplicacion.CanalDeCambios.CanalCaido;
import sched.sdk.aplicacion.FuenteAcademica.FuenteNoDisponible;
import sched.sdk.aplicacion.Motor.MotorNoDisponible;
import sched.sdk.dominio.Cambio;
import sched.sdk.dominio.Franja;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Grupo;

/** El ciclo completo con puertos falsos en memoria: nada de red ni de esperas reales. */
class SincronizadorTest {

    // ---- Falsos ----

    static class FuenteFalsa implements FuenteAcademica {
        FotoCatalogo actual;
        int fallos;
        boolean cerrada;

        @Override
        public void cerrar() {
            cerrada = true;
        }

        @Override
        public FotoCatalogo leer() throws FuenteNoDisponible {
            if (fallos > 0) {
                fallos--;
                throw new FuenteNoDisponible("base caída", null);
            }
            return actual;
        }
    }

    interface Guion {
        RespuestaMotor responder(long seq, Cambio cambio) throws CanalCaido;
    }

    record Envio(long seq, Cambio cambio, int canal) {
    }

    static final class MotorFalso implements Motor {
        final List<Long> cargas = new ArrayList<>();
        final List<FotoCatalogo> fotosCargadas = new ArrayList<>();
        final List<Envio> envios = new ArrayList<>();
        int canalesAbiertos;
        int fallosDeCarga;
        int fallosDeApertura;
        boolean cerrado;
        RuntimeException falloAlCerrar;
        /** Guiones, uno por canal abierto; si se agotan, Ack a todo. */
        final Deque<Guion> guiones = new ArrayDeque<>();

        @Override
        public void cargar(long seq, FotoCatalogo foto) throws MotorNoDisponible {
            if (fallosDeCarga > 0) {
                fallosDeCarga--;
                throw new MotorNoDisponible("UNAVAILABLE", null);
            }
            cargas.add(seq);
            fotosCargadas.add(foto);
        }

        @Override
        public CanalDeCambios abrirCambios() throws MotorNoDisponible {
            if (fallosDeApertura > 0) {
                fallosDeApertura--;
                throw new MotorNoDisponible("UNAVAILABLE", null);
            }
            int numero = ++canalesAbiertos;
            Guion guion = guiones.isEmpty() ? (seq, c) -> new RespuestaMotor.Ack(seq) : guiones.poll();
            return new CanalDeCambios() {
                boolean vivo = true;

                @Override
                public RespuestaMotor enviar(long seq, Cambio cambio, Duration espera) throws CanalCaido {
                    envios.add(new Envio(seq, cambio, numero));
                    try {
                        return guion.responder(seq, cambio);
                    } catch (CanalCaido e) {
                        vivo = false;
                        throw e;
                    }
                }

                @Override
                public boolean vivo() {
                    return vivo;
                }

                @Override
                public void close() {
                    vivo = false;
                }
            };
        }

        @Override
        public void close() {
            cerrado = true;
            if (falloAlCerrar != null) {
                throw falloAlCerrar;
            }
        }
    }

    static final class EstadoFalso implements EstadoLocal {
        Long guardado;

        @Override
        public OptionalLong ultimoSeq() {
            return guardado == null ? OptionalLong.empty() : OptionalLong.of(guardado);
        }

        @Override
        public void guardar(long ultimoSeq) {
            guardado = ultimoSeq;
        }
    }

    static final class RelojFalso implements Reloj {
        final List<Duration> esperas = new ArrayList<>();

        @Override
        public Instant ahora() {
            return Instant.EPOCH.plusSeconds(esperas.stream().mapToLong(Duration::toSeconds).sum());
        }

        @Override
        public void dormir(Duration duracion) {
            esperas.add(duracion);
        }
    }

    // ---- Montaje ----

    FuenteFalsa fuente;
    MotorFalso motor;
    EstadoFalso estado;
    RelojFalso reloj;
    AtomicBoolean detenido;
    Sincronizador sync;

    static Grupo grupo(String id, int libres) {
        return new Grupo(id, "MAT1", 30, libres, null, null, List.of(new Franja(1, 480, 600)));
    }

    static FotoCatalogo foto(Grupo... grupos) {
        Map<String, Grupo> m = new HashMap<>();
        for (Grupo g : grupos) {
            m.put(g.id(), g);
        }
        return new FotoCatalogo(m, Map.of("MAT1", 3), 20);
    }

    @BeforeEach
    void preparar() {
        fuente = new FuenteFalsa();
        motor = new MotorFalso();
        estado = new EstadoFalso();
        reloj = new RelojFalso();
        detenido = new AtomicBoolean();
        sync = new Sincronizador(fuente, motor, estado, reloj, Sincronizador.Parametros.porDefecto(), detenido::get);
    }

    @Test
    void alArrancarHaceCargaCompletaConSeqUnoYAbreUnStream() {
        fuente.actual = foto(grupo("A", 5));
        assertTrue(sync.iniciar());
        assertEquals(List.of(1L), motor.cargas);
        assertEquals(1, motor.canalesAbiertos);
        assertEquals(1L, estado.guardado);
    }

    @Test
    void alArrancarContinuaElSeqGuardado() {
        estado.guardado = 41L;
        fuente.actual = foto(grupo("A", 5));
        sync.iniciar();
        assertEquals(List.of(42L), motor.cargas);
    }

    @Test
    void sinCambiosNoSeEnviaNada() {
        fuente.actual = foto(grupo("A", 5));
        sync.iniciar();
        Resumen r = sync.ciclo();
        assertFalse(r.huboActividad());
        assertTrue(motor.envios.isEmpty());
    }

    @Test
    void loscambiosSalenConSeqConsecutivosYUnSoloStream() {
        fuente.actual = foto(grupo("A", 5), grupo("B", 5), grupo("C", 5));
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4), grupo("C", 5), grupo("D", 9));
        Resumen primero = sync.ciclo();
        fuente.actual = foto(grupo("A", 3), grupo("C", 5), grupo("D", 9));
        sync.ciclo();

        assertEquals(List.of(
                new Envio(2, new Cambio.GrupoBorrado("B"), 1),
                new Envio(3, new Cambio.GrupoActualizado(grupo("D", 9)), 1),
                new Envio(4, new Cambio.CuposCambiados("A", 4), 1),
                new Envio(5, new Cambio.CuposCambiados("A", 3), 1)), motor.envios);
        assertEquals(new Resumen(3, 1, 1, 1, 0, 4), primero);
        assertEquals(5L, estado.guardado);
        assertEquals(1, motor.canalesAbiertos, "un solo stream durante toda la vida del agente");
    }

    @Test
    void resyncRequeridoHaceCargaCompletaYContinua() {
        fuente.actual = foto(grupo("A", 5));
        motor.guiones.add((seq, c) -> new RespuestaMotor.ResyncRequerido(1, seq));
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4));
        Resumen r = sync.ciclo();

        assertEquals(List.of(1L, 2L), motor.cargas, "la carga usa seq nuevo (último + 1) y reinicia la secuencia");
        assertEquals(1, r.recargas());
        assertEquals(foto(grupo("A", 4)), motor.fotosCargadas.get(1), "relee la fuente");
        assertFalse(sync.ciclo().huboActividad(), "tras la carga ya no hay diferencias");
        fuente.actual = foto(grupo("A", 3));
        sync.ciclo();
        assertEquals(3L, motor.envios.get(motor.envios.size() - 1).seq(), "después de la carga (seq 2) sigue el 3");
    }

    @Test
    void rechazadoNoAvanzaElSeqDelEventoYHaceCargaCompleta() {
        fuente.actual = foto(grupo("A", 5));
        motor.guiones.add((seq, c) -> new RespuestaMotor.Rechazado(seq, "datos inválidos"));
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4));
        sync.ciclo();

        assertEquals(2L, motor.envios.get(0).seq());
        assertEquals(List.of(1L, 2L), motor.cargas, "el seq 2 no se consumió: la carga lo usa");
        assertEquals(2L, sync.ultimoSeq());
    }

    @Test
    void cambioDeCreditosHaceCargaCompletaSinEventos() {
        fuente.actual = foto(grupo("A", 5));
        sync.iniciar();
        fuente.actual = new FotoCatalogo(Map.of("A", grupo("A", 5)), Map.of("MAT1", 4), 20);
        Resumen r = sync.ciclo();
        assertEquals(1, r.recargas());
        assertEquals(List.of(1L, 2L), motor.cargas);
        assertTrue(motor.envios.isEmpty());
    }

    @Test
    void siSeCaeElStreamReconectaYReenviaElMismoSeq() {
        fuente.actual = foto(grupo("A", 5), grupo("B", 5));
        int[] llamadas = {0};
        // Canal 1: confirma el primer cambio y se cae al enviar el segundo. Canal 2: confirma todo.
        motor.guiones.add((seq, c) -> {
            if (llamadas[0]++ == 0) {
                return new RespuestaMotor.Ack(seq);
            }
            throw new CanalCaido("UNAVAILABLE", null);
        });
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4), grupo("B", 4));
        Resumen r = sync.ciclo();

        assertEquals(List.of(new Envio(2, new Cambio.CuposCambiados("A", 4), 1),
                new Envio(3, new Cambio.CuposCambiados("B", 4), 1),
                new Envio(3, new Cambio.CuposCambiados("B", 4), 2)), motor.envios,
                "se reenvía B con el MISMO seq por un canal nuevo");
        assertEquals(2, r.enviados());
        assertEquals(List.of(Duration.ofSeconds(1)), reloj.esperas, "espera de 1 s antes de reconectar");
        assertEquals(3L, sync.ultimoSeq());
        assertEquals(List.of(1L), motor.cargas, "no hace falta carga completa si el motor confirma el reenvío");
    }

    @Test
    void siElReenvioSeEncuentraConUnHuecoHaceCargaCompleta() {
        fuente.actual = foto(grupo("A", 5));
        motor.guiones.add((seq, c) -> {
            throw new CanalCaido("UNAVAILABLE", null);
        });
        motor.guiones.add((seq, c) -> new RespuestaMotor.ResyncRequerido(0, seq));
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4));
        Resumen r = sync.ciclo();
        assertEquals(1, r.recargas());
        assertEquals(List.of(1L, 2L), motor.cargas);
    }

    @Test
    void reconexionUsaEsperaCrecienteHastaElTope() {
        fuente.actual = foto(grupo("A", 5));
        motor.guiones.add((seq, c) -> {
            throw new CanalCaido("UNAVAILABLE", null);
        });
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4));
        motor.fallosDeApertura = 7;
        sync.ciclo();
        assertEquals(List.of(1L, 2L, 4L, 8L, 16L, 30L, 30L, 30L), reloj.esperas.stream().map(Duration::toSeconds).toList());
        assertEquals(2L, sync.ultimoSeq());
    }

    @Test
    void unCicloInterrumpidoNoPierdeNiDuplicaCambios() {
        fuente.actual = foto(grupo("A", 5), grupo("B", 5), grupo("C", 5));
        // Se pide detener justo al confirmar el primer cambio (seq 2).
        motor.guiones.add((seq, c) -> {
            if (seq == 2) {
                detenido.set(true);
            }
            return new RespuestaMotor.Ack(seq);
        });
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4), grupo("B", 4), grupo("C", 4));
        Resumen interrumpido = sync.ciclo();
        assertEquals(1, interrumpido.enviados(), "se terminó el cambio en curso y no se siguió");

        // El siguiente ciclo compara contra lo que el motor sí confirmó: solo envía lo que falta.
        detenido.set(false);
        assertEquals(2, sync.ciclo().enviados());
        assertEquals(List.of(new Cambio.CuposCambiados("A", 4), new Cambio.CuposCambiados("B", 4),
                new Cambio.CuposCambiados("C", 4)), motor.envios.stream().map(Envio::cambio).toList());
        assertEquals(List.of(2L, 3L, 4L), motor.envios.stream().map(Envio::seq).toList());
        assertFalse(sync.ciclo().huboActividad());
    }

    @Test
    void siLaBaseFallaEnUnCicloSeSigue() {
        fuente.actual = foto(grupo("A", 5));
        sync.iniciar();
        fuente.fallos = 1;
        assertFalse(sync.ciclo().huboActividad());
        fuente.actual = foto(grupo("A", 4));
        assertEquals(1, sync.ciclo().enviados());
    }

    @Test
    void alArrancarReintentaConEsperaCrecienteSiLaBaseOElMotorNoEstanListos() {
        fuente.actual = foto(grupo("A", 5));
        fuente.fallos = 2;
        motor.fallosDeCarga = 2;
        assertTrue(sync.iniciar());
        assertEquals(List.of(1L, 2L, 4L, 8L), reloj.esperas.stream().map(Duration::toSeconds).toList());
        assertEquals(List.of(1L), motor.cargas);
    }

    @Test
    void siSePideDetenerMientrasReintentaIniciarDevuelveFalso() {
        fuente.actual = foto(grupo("A", 5));
        motor.fallosDeCarga = 100;
        detenido.set(true);
        assertFalse(sync.iniciar());
        assertTrue(motor.cargas.isEmpty());
    }

    @Test
    void cerrarCierraElMotorYGuardaElEstado() {
        fuente.actual = foto(grupo("A", 5));
        sync.iniciar();
        sync.cerrar();
        assertTrue(motor.cerrado);
        assertEquals(1L, estado.guardado);
    }

    @Test
    void cerrarLiberaLaFuenteYGuardaElEstadoAunqueElMotorFalleAlCerrar() {
        fuente.actual = foto(grupo("A", 5));
        sync.iniciar();
        motor.falloAlCerrar = new IllegalStateException("el motor no cierra");

        assertThrows(IllegalStateException.class, sync::cerrar);

        assertTrue(fuente.cerrada);
        assertEquals(1L, estado.guardado);
    }

    @Test
    void siElStreamMurioEntreCiclosSeReabreSinCambios() {
        fuente.actual = foto(grupo("A", 5));
        motor.guiones.add((seq, c) -> {
            throw new CanalCaido("x", null);
        });
        sync.iniciar();
        fuente.actual = foto(grupo("A", 4));
        sync.ciclo();              // cae el canal 1 y reenvía por el 2
        assertEquals(2, motor.canalesAbiertos);
    }
}
