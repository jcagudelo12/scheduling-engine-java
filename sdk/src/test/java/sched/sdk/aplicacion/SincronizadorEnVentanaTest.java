package sched.sdk.aplicacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import sched.sdk.aplicacion.Motor.MotorNoDisponible;
import sched.sdk.dominio.Cambio;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Franja;
import sched.sdk.dominio.Grupo;

/**
 * El envío con ventana (varios cambios en vuelo por el mismo stream): orden, límite de la ventana, caída a mitad de
 * ventana, reenvío tras reconectar, recarga con cambios en vuelo y apagado. El motor falso responde una vez por evento y
 * en orden, como el real, y recuerda cuál fue el último seq que "aplicó" para comportarse como la ingesta (repetido = Ack
 * sin efecto; hueco = pide resincronizar).
 */
class SincronizadorEnVentanaTest {

    /** Lo que un guion hace con un evento escrito. */
    sealed interface Accion {
        /** Responde normalmente (la ingesta idempotente por seq). */
        record Normal() implements Accion {
        }

        /** Responde esto, tal cual. */
        record Responde(RespuestaMotor respuesta) implements Accion {
        }

        /** El stream se rompe: la lectura de esta respuesta (y las siguientes) falla. Lo escrito después se ignora o falla según el motor. */
        record Cae() implements Accion {
        }

        /** El motor aplica el evento pero el stream se corta antes de que el SDK lea el {@code Ack} (se pierde la confirmación). */
        record AplicaYCae() implements Accion {
        }

        /** El stream falla en el acto, al escribir. */
        record CaeAlEscribir() implements Accion {
        }
    }

    interface Guion {
        Accion alEscribir(long seq);
    }

    record Escrito(long seq, Cambio cambio, int canal) {
    }

    static final class RelojAvanzable implements Reloj {
        Instant ahora = Instant.EPOCH;
        final List<Duration> esperas = new ArrayList<>();

        @Override
        public Instant ahora() {
            return ahora;
        }

        @Override
        public void dormir(Duration duracion) {
            esperas.add(duracion);
            ahora = ahora.plus(duracion);
        }

        void avanzar(Duration d) {
            ahora = ahora.plus(d);
        }
    }

    static final class EstadoConHistorial implements EstadoLocal {
        final List<Long> guardados = new ArrayList<>();

        @Override
        public OptionalLong ultimoSeq() {
            return guardados.isEmpty() ? OptionalLong.empty() : OptionalLong.of(guardados.get(guardados.size() - 1));
        }

        @Override
        public void guardar(long ultimoSeq) {
            guardados.add(ultimoSeq);
        }
    }

    static final class FuenteFalsa implements FuenteAcademica {
        FotoCatalogo actual;

        @Override
        public FotoCatalogo leer() {
            return actual;
        }

        @Override
        public void cerrar() {
        }
    }

    class MotorVentana implements Motor {
        final List<Long> cargas = new ArrayList<>();
        final List<Escrito> escritos = new ArrayList<>();
        /** El último seq que el motor "aplicó" (como el de la ingesta); las cargas lo reinician. */
        long aplicado;
        /** Cada seq que el motor aplicó de verdad (no los repetidos), en orden. */
        final List<Long> aplicadosEnOrden = new ArrayList<>();
        boolean resyncSticky;
        int canalesAbiertos;
        int enVueloMaximo;
        final Deque<Guion> guiones = new ArrayDeque<>();
        /** Si es {@code true}, escribir en un stream roto falla; si no, se ignora en silencio (como un stream cancelado). */
        boolean escribirEnRotoFalla = true;
        /** Cuántos eventos se enviaron por el camino de "uno y esperar" ({@code enviar}). */
        int enviadosEnSerie;

        @Override
        public void cargar(long seq, FotoCatalogo foto) {
            cargas.add(seq);
            aplicado = seq;
            resyncSticky = false;
        }

        @Override
        public CanalDeCambios abrirCambios() throws MotorNoDisponible {
            int numero = ++canalesAbiertos;
            Guion guion = guiones.isEmpty() ? seq -> new Accion.Normal() : guiones.poll();
            Deque<Object> respuestas = new ArrayDeque<>();
            return new CanalDeCambios() {
                boolean vivo = true;
                boolean roto;

                @Override
                public RespuestaMotor enviar(long seq, Cambio cambio, Duration espera) {
                    enviadosEnSerie++;
                    escritos.add(new Escrito(seq, cambio, numero));
                    return ingesta(seq);
                }

                @Override
                public boolean admiteEnVuelo() {
                    return true;
                }

                @Override
                public void enviarSinEsperar(long seq, Cambio cambio) throws CanalCaido {
                    if (roto) {
                        if (escribirEnRotoFalla) {
                            throw new CanalCaido("stream roto", null);
                        }
                        return;
                    }
                    escritos.add(new Escrito(seq, cambio, numero));
                    switch (guion.alEscribir(seq)) {
                        case Accion.Normal n -> respuestas.add(ingesta(seq));
                        case Accion.Responde r -> respuestas.add(r.respuesta());
                        case Accion.Cae c -> {
                            roto = true;
                            respuestas.add(c);
                        }
                        case Accion.AplicaYCae c -> {
                            ingesta(seq);
                            roto = true;
                            respuestas.add(new Accion.Cae());
                        }
                        case Accion.CaeAlEscribir c -> {
                            roto = true;
                            vivo = false;
                            throw new CanalCaido("cayó al escribir", null);
                        }
                    }
                    enVueloMaximo = Math.max(enVueloMaximo, respuestas.size());
                }

                @Override
                public RespuestaMotor esperarRespuesta(Duration espera) throws CanalCaido {
                    Object r = respuestas.poll();
                    if (r == null) {
                        vivo = false;
                        throw new CanalCaido("sin respuesta", null);
                    }
                    if (r instanceof Accion.Cae) {
                        vivo = false;
                        respuestas.clear();
                        throw new CanalCaido("el stream se cortó", null);
                    }
                    reloj.avanzar(Duration.ofMillis(5));
                    return (RespuestaMotor) r;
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

        /** Lo que haría la ingesta con un evento: aplicar el siguiente, confirmar el repetido, pedir resync si hay hueco. */
        private RespuestaMotor ingesta(long seq) {
            long esperado = aplicado + 1;
            if (seq < esperado) {
                return new RespuestaMotor.Ack(seq);
            }
            if (resyncSticky || seq > esperado) {
                resyncSticky = true;
                return new RespuestaMotor.ResyncRequerido(esperado, seq);
            }
            aplicado = seq;
            aplicadosEnOrden.add(seq);
            return new RespuestaMotor.Ack(seq);
        }

        @Override
        public void close() {
        }
    }

    /** Registra las métricas que importan aquí. */
    static final class Registro implements Metricas {
        final List<Double> segundosDeEnvio = new ArrayList<>();
        final List<Integer> cambiosPorEnvio = new ArrayList<>();
        int erroresStream;

        @Override
        public void envioDeCiclo(double segundos, int cambios) {
            segundosDeEnvio.add(segundos);
            cambiosPorEnvio.add(cambios);
        }

        @Override
        public void error(Origen origen) {
            if (origen == Origen.STREAM) {
                erroresStream++;
            }
        }
    }

    FuenteFalsa fuente;
    MotorVentana motor;
    EstadoConHistorial estado;
    RelojAvanzable reloj;
    AtomicBoolean detenido;
    Registro registro;

    static Grupo grupo(String id, int libres) {
        return new Grupo(id, "MAT1", 30, libres, null, null, List.of(new Franja(1, 480, 600)));
    }

    /** Grupos G01..Gnn con ese cupo. */
    static FotoCatalogo foto(int cuantos, int libres) {
        Map<String, Grupo> m = new HashMap<>();
        for (int i = 1; i <= cuantos; i++) {
            String id = String.format("G%02d", i);
            m.put(id, grupo(id, libres));
        }
        return new FotoCatalogo(m, Map.of("MAT1", 3), 20);
    }

    @BeforeEach
    void preparar() {
        fuente = new FuenteFalsa();
        motor = new MotorVentana();
        estado = new EstadoConHistorial();
        reloj = new RelojAvanzable();
        detenido = new AtomicBoolean();
        registro = new Registro();
    }

    private Sincronizador sync(int ventana) {
        return new Sincronizador(fuente, motor, estado, reloj,
                new Sincronizador.Parametros(IntervaloAdaptable.Politica.fija(Duration.ofSeconds(2)), Duration.ofSeconds(10),
                        Sincronizador.Parametros.TOPE_RETROCESO, ventana),
                detenido::get, registro);
    }

    private static List<Long> seqs(List<Escrito> escritos) {
        return escritos.stream().map(Escrito::seq).toList();
    }

    @Test
    void losCambiosSalenEnOrdenSinPasarDelTamanoDeLaVentanaYSeConfirmanTodos() {
        fuente.actual = foto(10, 5);
        Sincronizador sync = sync(4);
        sync.iniciar();
        fuente.actual = foto(10, 4);
        Resumen r = sync.ciclo();

        assertEquals(10, r.enviados());
        assertEquals(List.of(2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L), seqs(motor.escritos));
        assertEquals("G01", ((Cambio.CuposCambiados) motor.escritos.get(0).cambio()).id(), "en el orden determinista del diff");
        assertEquals("G10", ((Cambio.CuposCambiados) motor.escritos.get(9).cambio()).id());
        assertEquals(4, motor.enVueloMaximo, "la ventana se llena y no se pasa");
        assertEquals(11L, sync.ultimoSeq());
        assertEquals(List.of(1L, 5L, 9L, 11L), estado.guardados,
                "el seq guardado avanza cada 4 confirmaciones (el tamaño de la ventana) y al vaciarse esta, siempre sobre lo confirmado");
        assertEquals(1, motor.canalesAbiertos);
        assertFalse(sync.ciclo().huboActividad(), "todo quedó confirmado: no hay diferencias");
    }

    @Test
    void conMenosCambiosQueLaVentanaTodosVanEnVueloAntesDeLaPrimeraConfirmacion() {
        fuente.actual = foto(3, 5);
        Sincronizador sync = sync(32);
        sync.iniciar();
        fuente.actual = foto(3, 4);
        sync.ciclo();
        assertEquals(3, motor.enVueloMaximo);
        assertEquals(4L, sync.ultimoSeq());
    }

    @Test
    void laVentanaDeUnoEsElEnvioDeUnoEnUnoDeSiempre() {
        fuente.actual = foto(3, 5);
        Sincronizador sync = sync(1);
        sync.iniciar();
        fuente.actual = foto(3, 4);
        assertEquals(3, sync.ciclo().enviados());
        assertEquals(3, motor.enviadosEnSerie, "con ventana 1 se usa enviar() y espera cada confirmación");
        assertEquals(0, motor.enVueloMaximo);
        assertEquals(List.of(2L, 3L, 4L), seqs(motor.escritos));
    }

    @Test
    void siSeCaeElStreamALaMitadDeLaVentanaSeReenvianTodosLosNoConfirmadosEnOrdenYConLosMismosSeq() {
        fuente.actual = foto(8, 5);
        // Canal 1: confirma 2 y 3; el stream se corta en el 4 (lo que se escribe después, el 5 y el 6, se pierde en silencio).
        motor.guiones.add(seq -> seq == 4 ? new Accion.Cae() : new Accion.Normal());
        motor.escribirEnRotoFalla = false;
        Sincronizador sync = sync(3);
        sync.iniciar();
        fuente.actual = foto(8, 4);
        Resumen r = sync.ciclo();

        assertEquals(8, r.enviados());
        assertEquals(9L, sync.ultimoSeq());
        List<Escrito> canal1 = motor.escritos.stream().filter(e -> e.canal() == 1).toList();
        List<Escrito> canal2 = motor.escritos.stream().filter(e -> e.canal() == 2).toList();
        assertEquals(List.of(2L, 3L, 4L), seqs(canal1));
        assertEquals(List.of(4L, 5L, 6L, 7L, 8L, 9L), seqs(canal2),
                "el canal nuevo recibe desde el primero sin confirmar (el 4), con el 5 y el 6 que iban en vuelo, en orden y con los mismos seq");
        assertEquals(canal1.get(2).cambio(), canal2.get(0).cambio(), "el seq 4 lleva el MISMO cambio");
        assertEquals(List.of(1L, 3L, 6L, 9L), estado.guardados,
                "se guarda hasta el 3 (lo confirmado) al caer el stream, y luego cada 3 confirmaciones y al terminar: sin retrocesos ni pasar de lo confirmado");
        assertEquals(1, registro.erroresStream);
        assertEquals(List.of(Duration.ofSeconds(1)), reloj.esperas, "espera de 1 s antes de reconectar");
        assertEquals(List.of(1L), motor.cargas, "no hace falta carga completa si el motor confirma el reenvío");
    }

    @Test
    void siLaEscrituraFallaALaMitadDeLaVentanaTambienSeReenviaTodo() {
        fuente.actual = foto(6, 5);
        motor.guiones.add(seq -> seq == 4 ? new Accion.CaeAlEscribir() : new Accion.Normal());
        Sincronizador sync = sync(6);
        sync.iniciar();
        fuente.actual = foto(6, 4);
        sync.ciclo();

        // El 2 y el 3 estaban en vuelo (sin respuesta leída) cuando falló la escritura del 4: se reenvían los tres.
        assertEquals(List.of(2L, 3L, 4L), seqs(motor.escritos.stream().filter(e -> e.canal() == 1).toList()));
        assertEquals(List.of(2L, 3L, 4L, 5L, 6L, 7L), seqs(motor.escritos.stream().filter(e -> e.canal() == 2).toList()));
        assertEquals(7L, sync.ultimoSeq());
        assertEquals(List.of(1L, 7L), estado.guardados, "nada estaba confirmado al fallar la escritura: se guarda al terminar");
    }

    @Test
    void siElMotorYaAplicoUnCambioPeroSeCortoSuAckElReenvioSeConfirmaComoRepetidoSinAplicarloDosVeces() {
        fuente.actual = foto(5, 5);
        // El motor aplica el 2 pero el stream se corta antes de que el SDK lea su Ack; lo que se escribe después se pierde.
        motor.guiones.add(seq -> seq == 2 ? new Accion.AplicaYCae() : new Accion.Normal());
        motor.escribirEnRotoFalla = false;
        Sincronizador sync = sync(5);
        sync.iniciar();
        fuente.actual = foto(5, 4);
        Resumen r = sync.ciclo();

        assertEquals(5, r.enviados());
        assertEquals(6L, sync.ultimoSeq());
        assertEquals(List.of(2L, 3L, 4L, 5L, 6L), seqs(motor.escritos.stream().filter(e -> e.canal() == 2).toList()),
                "se reenvía desde el 2, que el SDK no vio confirmado");
        assertEquals(List.of(2L, 3L, 4L, 5L, 6L), motor.aplicadosEnOrden, "el motor aplicó cada seq una sola vez y en orden (el 2 repetido no se aplicó)");
        assertEquals(List.of(1L, 6L), estado.guardados);
        assertEquals(2, motor.canalesAbiertos);
    }

    @Test
    void unaRespuestaFueraDeOrdenSeTrataComoStreamRoto() {
        fuente.actual = foto(3, 5);
        motor.guiones.add(seq -> seq == 3 ? new Accion.Responde(new RespuestaMotor.Ack(99))
                : seq == 4 ? new Accion.Responde(new RespuestaMotor.Ack(4)) : new Accion.Normal());
        Sincronizador sync = sync(4);
        sync.iniciar();
        fuente.actual = foto(3, 4);
        sync.ciclo();
        assertEquals(4L, sync.ultimoSeq());
        assertEquals(List.of(1L, 2L, 4L), estado.guardados, "el Ack del 99 no se acepta ni salta el 3: se guarda el 2 al detectarlo y el 4 al terminar");
        assertEquals(1, registro.erroresStream);
    }

    @Test
    void siElMotorPideRecargarConCambiosEnVueloSeDescartanSusRespuestasYSeHaceLaCargaCompleta() {
        fuente.actual = foto(6, 5);
        // El motor pierde el hilo en el seq 4: el 4, el 5 y el 6 (ya en vuelo) piden resincronizar.
        motor.guiones.add(seq -> seq == 4 ? new Accion.Responde(new RespuestaMotor.ResyncRequerido(3, 4)) : new Accion.Normal());
        Sincronizador sync = sync(5);
        sync.iniciar();
        fuente.actual = foto(6, 4);
        Resumen r = sync.ciclo();

        assertEquals(1, r.recargas());
        assertEquals(2, r.enviados(), "solo se confirmaron el 2 y el 3 antes de la recarga");
        assertEquals(List.of(1L, 4L), motor.cargas, "la carga usa el siguiente al último confirmado (3) y reinicia la secuencia");
        assertEquals(4L, sync.ultimoSeq());
        assertEquals(List.of(1L, 4L), estado.guardados, "lo confirmado antes del pedido de recarga lo reemplaza la carga, que guarda el 4");
        assertEquals(1, motor.canalesAbiertos, "el stream sigue abierto: se leyeron las respuestas pendientes en vez de cerrarlo");
        assertEquals(List.of(2L, 3L, 4L, 5L, 6L, 7L), seqs(motor.escritos),
                "la ventana ya había avanzado hasta el 7 cuando llegó el pedido de recarga; después no se escribe nada más");

        // La carga ya incluyó los cupos nuevos: el ciclo siguiente no tiene diferencias.
        assertFalse(sync.ciclo().huboActividad());
        fuente.actual = foto(6, 3);
        assertEquals(6, sync.ciclo().enviados());
        assertEquals(5L, motor.escritos.get(motor.escritos.size() - 6).seq(), "tras la carga (seq 4) sigue el 5");
    }

    @Test
    void unRechazoConCambiosEnVueloTambienHaceCargaCompleta() {
        fuente.actual = foto(4, 5);
        motor.guiones.add(seq -> seq == 2 ? new Accion.Responde(new RespuestaMotor.Rechazado(2, "datos inválidos")) : new Accion.Normal());
        Sincronizador sync = sync(4);
        sync.iniciar();
        fuente.actual = foto(4, 4);
        Resumen r = sync.ciclo();
        assertEquals(1, r.recargas());
        assertEquals(0, r.enviados());
        assertEquals(List.of(1L, 2L), motor.cargas, "el seq del rechazado no se consumió: la carga lo usa");
        assertEquals(1, motor.canalesAbiertos);
    }

    @Test
    void alApagarNoSeEscribeNadaNuevoPeroSeEsperaLaConfirmacionDeLoQueIbaEnVuelo() {
        fuente.actual = foto(8, 5);
        // Se pide detener cuando el motor ya recibió los 4 primeros cambios (la ventana).
        motor.guiones.add(seq -> {
            if (seq == 5) {
                detenido.set(true);
            }
            return new Accion.Normal();
        });
        Sincronizador sync = sync(4);
        sync.iniciar();
        fuente.actual = foto(8, 4);
        Resumen interrumpido = sync.ciclo();

        assertEquals(4, interrumpido.enviados(), "los 4 que iban en vuelo se confirmaron");
        assertEquals(List.of(2L, 3L, 4L, 5L), seqs(motor.escritos));
        assertEquals(5L, sync.ultimoSeq());
        assertEquals(5L, estado.ultimoSeq().orElseThrow());

        // El siguiente arranque envía solo lo que faltaba, sin repetir ni saltar.
        detenido.set(false);
        assertEquals(4, sync.ciclo().enviados());
        assertEquals(List.of(2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L), seqs(motor.escritos));
        assertFalse(sync.ciclo().huboActividad());
    }

    @Test
    void siElStreamCaeMientrasSeApagaNoSeReconectaNiSeEspera() {
        fuente.actual = foto(4, 5);
        // Se pide detener al escribir el primero; el stream se corta en el segundo (lo que sigue se pierde en silencio).
        motor.guiones.add(seq -> {
            detenido.set(true);
            return seq == 3 ? new Accion.Cae() : new Accion.Normal();
        });
        motor.escribirEnRotoFalla = false;
        Sincronizador sync = sync(4);
        sync.iniciar();
        fuente.actual = foto(4, 4);
        Resumen r = sync.ciclo();

        assertEquals(1, r.enviados(), "se confirma lo que llegó antes del corte (el 2) y nada más");
        assertEquals(2L, sync.ultimoSeq());
        assertEquals(1, motor.canalesAbiertos, "no se reabre el stream al apagar");
        assertTrue(reloj.esperas.isEmpty(), "ni se duerme el retroceso");
        assertEquals(List.of(2L, 3L), seqs(motor.escritos));
    }

    @Test
    void midePorCicloCuantoTardaElEnvioYCuantosCambiosConfirmo() {
        fuente.actual = foto(6, 5);
        Sincronizador sync = sync(3);
        sync.iniciar();
        sync.ciclo(); // sin cambios: no se informa
        assertTrue(registro.segundosDeEnvio.isEmpty());

        fuente.actual = foto(6, 4);
        sync.ciclo();
        assertEquals(List.of(6), registro.cambiosPorEnvio);
        // 6 confirmaciones de 5 ms cada una en el reloj de la prueba.
        assertEquals(0.030, registro.segundosDeEnvio.get(0), 1e-9);

        fuente.actual = foto(6, 3);
        sync.ciclo();
        assertEquals(List.of(6, 6), registro.cambiosPorEnvio, "uno por ciclo con cambios");
    }

    @Test
    void sinCanalQueAdmitaVentanaSigueEnviandoDeUnoEnUno() {
        // Un canal "viejo" (solo enviar) con ventana 32: el sincronizador lo detecta y no usa la ventana.
        MotorVentana viejo = new MotorVentana() {
            @Override
            public CanalDeCambios abrirCambios() {
                return new CanalDeCambios() {
                    @Override
                    public RespuestaMotor enviar(long seq, Cambio cambio, Duration espera) {
                        escritos.add(new Escrito(seq, cambio, 1));
                        return new RespuestaMotor.Ack(seq);
                    }

                    @Override
                    public boolean vivo() {
                        return true;
                    }

                    @Override
                    public void close() {
                    }
                };
            }
        };
        fuente.actual = foto(3, 5);
        Sincronizador sync = new Sincronizador(fuente, viejo, estado, reloj,
                new Sincronizador.Parametros(IntervaloAdaptable.Politica.fija(Duration.ofSeconds(2)), Duration.ofSeconds(10),
                        Sincronizador.Parametros.TOPE_RETROCESO, 32),
                detenido::get, registro);
        sync.iniciar();
        fuente.actual = foto(3, 4);
        assertEquals(3, sync.ciclo().enviados());
        assertEquals(List.of(2L, 3L, 4L), seqs(viejo.escritos));
    }
}
