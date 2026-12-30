package sched.sdk.adaptadores.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.proto.institution.v1.Ack;
import sched.proto.institution.v1.CatalogChunk;
import sched.proto.institution.v1.CatalogEvent;
import sched.proto.institution.v1.CatalogEventsServiceGrpc;
import sched.proto.institution.v1.CatalogServiceGrpc;
import sched.proto.institution.v1.LoadCatalogResponse;
import sched.proto.institution.v1.Rejected;
import sched.proto.institution.v1.ResyncRequired;
import sched.proto.institution.v1.SyncStatus;
import sched.sdk.aplicacion.CanalDeCambios;
import sched.sdk.aplicacion.CanalDeCambios.CanalCaido;
import sched.sdk.aplicacion.Motor.CargaRechazada;
import sched.sdk.aplicacion.Motor.MotorNoDisponible;
import sched.sdk.aplicacion.RespuestaMotor;
import sched.sdk.dominio.Cambio;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Franja;
import sched.sdk.dominio.Grupo;

/** El adaptador contra un servidor gRPC falso en el mismo proceso que implementa los dos servicios del motor. */
class MotorGrpcTest {

    private Server servidor;
    private MotorGrpc motor;

    // Lo que el servidor falso vio.
    private final List<List<CatalogChunk>> cargas = new CopyOnWriteArrayList<>();
    private final List<CatalogEvent> eventos = new CopyOnWriteArrayList<>();
    private final AtomicInteger streamsAbiertos = new AtomicInteger();

    // Lo que el servidor falso hará.
    private volatile Status errorDeCarga;
    private volatile Function<CatalogEvent, SyncStatus> respuesta = e ->
            SyncStatus.newBuilder().setAck(Ack.newBuilder().setSeq(e.getSeq())).build();
    private volatile boolean callar;

    @BeforeEach
    void arrancar() throws Exception {
        String nombre = "motor-falso-" + UUID.randomUUID();
        servidor = InProcessServerBuilder.forName(nombre).directExecutor()
                .addService(new CatalogServiceGrpc.CatalogServiceImplBase() {
                    @Override
                    public StreamObserver<CatalogChunk> loadCatalog(StreamObserver<LoadCatalogResponse> salida) {
                        List<CatalogChunk> recibidos = new CopyOnWriteArrayList<>();
                        return new StreamObserver<>() {
                            @Override
                            public void onNext(CatalogChunk chunk) {
                                recibidos.add(chunk);
                            }

                            @Override
                            public void onError(Throwable t) {
                            }

                            @Override
                            public void onCompleted() {
                                if (errorDeCarga != null) {
                                    salida.onError(errorDeCarga.asRuntimeException());
                                    return;
                                }
                                cargas.add(recibidos);
                                salida.onNext(LoadCatalogResponse.newBuilder()
                                        .setSeq(recibidos.get(0).getSeq())
                                        .setSectionsLoaded(recibidos.stream().mapToInt(CatalogChunk::getSectionsCount).sum())
                                        .build());
                                salida.onCompleted();
                            }
                        };
                    }
                })
                .addService(new CatalogEventsServiceGrpc.CatalogEventsServiceImplBase() {
                    @Override
                    public StreamObserver<CatalogEvent> syncChanges(StreamObserver<SyncStatus> salida) {
                        streamsAbiertos.incrementAndGet();
                        return new StreamObserver<>() {
                            @Override
                            public void onNext(CatalogEvent evento) {
                                eventos.add(evento);
                                if (!callar) {
                                    salida.onNext(respuesta.apply(evento));
                                }
                            }

                            @Override
                            public void onError(Throwable t) {
                            }

                            @Override
                            public void onCompleted() {
                                salida.onCompleted();
                            }
                        };
                    }
                })
                .build().start();
        motor = new MotorGrpc(InProcessChannelBuilder.forName(nombre).directExecutor().build(), 200, Duration.ofSeconds(5));
    }

    @AfterEach
    void parar() {
        motor.close();
        servidor.shutdownNow();
    }

    private static Grupo grupo(String id, String curso) {
        return new Grupo(id, curso, 30, 10, null, null, List.of(new Franja(2, 60, 120), new Franja(1, 480, 600)));
    }

    private static FotoCatalogo fotoDe(int grupos, int cursos) {
        Map<String, Grupo> g = new HashMap<>();
        for (int i = 0; i < grupos; i++) {
            g.put(String.format("G%04d", i), grupo(String.format("G%04d", i), "C0"));
        }
        Map<String, Integer> c = new HashMap<>();
        for (int i = 0; i < cursos; i++) {
            c.put(String.format("C%04d", i), i % 5);
        }
        return new FotoCatalogo(g, c, 18);
    }

    @Test
    void laCargaVaEnBloquesDe200ConElMismoSeqYLasReglasSoloEnElPrimero() throws Exception {
        motor.cargar(7, fotoDe(450, 450));

        List<CatalogChunk> bloques = cargas.get(0);
        assertEquals(3, bloques.size());
        assertEquals(List.of(200, 200, 50), bloques.stream().map(CatalogChunk::getSectionsCount).toList());
        assertEquals(List.of(200, 200, 50), bloques.stream().map(CatalogChunk::getCoursesCount).toList());
        assertTrue(bloques.stream().allMatch(b -> b.getSeq() == 7));
        assertEquals(List.of(true, false, false), bloques.stream().map(CatalogChunk::hasRules).toList());
        assertEquals(18, bloques.get(0).getRules().getMaxCredits());
        // Cada grupo exactamente una vez, ordenados.
        assertEquals("G0000", bloques.get(0).getSections(0).getSectionId());
        assertEquals("G0449", bloques.get(2).getSections(49).getSectionId());
    }

    @Test
    void lasAsignaturasSePuedenRepartirEnMasBloquesQueLosGrupos() throws Exception {
        motor.cargar(1, fotoDe(10, 450));
        List<CatalogChunk> bloques = cargas.get(0);
        assertEquals(3, bloques.size());
        assertEquals(10, bloques.stream().mapToInt(CatalogChunk::getSectionsCount).sum());
        assertEquals(450, bloques.stream().mapToInt(CatalogChunk::getCoursesCount).sum());
        assertEquals(1, bloques.stream().filter(CatalogChunk::hasRules).count());
    }

    @Test
    void unCatalogoVacioEnvia_unBloqueConLasReglas() throws Exception {
        motor.cargar(3, new FotoCatalogo(Map.of(), Map.of(), 0));
        assertEquals(1, cargas.get(0).size());
        assertTrue(cargas.get(0).get(0).hasRules());
    }

    @Test
    void lasSeccionesLlevanFranjasOrdenadasYJornadaYSedeSoloSiHay() throws Exception {
        Grupo conTodo = new Grupo("A", "C0", 30, 10, "diurna", "Norte", List.of(new Franja(2, 60, 120), new Franja(1, 480, 600)));
        motor.cargar(1, new FotoCatalogo(Map.of("A", conTodo, "B", grupo("B", "C0")), Map.of(), 0));
        var secciones = cargas.get(0).get(0).getSectionsList();
        var a = secciones.get(0);
        assertEquals("diurna", a.getShift());
        assertEquals("Norte", a.getCampus());
        assertEquals(1, a.getSlots(0).getDayValue());
        assertEquals(480, a.getSlots(0).getStartMinute());
        assertEquals(2, a.getSlots(1).getDayValue());
        assertEquals(30, a.getCapacity());
        assertEquals(10, a.getAvailableSeats());
        assertFalse(secciones.get(1).hasShift());
        assertFalse(secciones.get(1).hasCampus());
    }

    @Test
    void lasFechasViajanEnIsoSoloCuandoElGrupoLasTiene() throws Exception {
        Grupo mitad = new Grupo("A", "C0", 30, 10, null, null, List.of(new Franja(1, 480, 600)),
                LocalDate.of(2027, 1, 8), LocalDate.of(2027, 3, 14));
        motor.cargar(1, new FotoCatalogo(Map.of("A", mitad, "B", grupo("B", "C0")), Map.of(), 0));
        var secciones = cargas.get(0).get(0).getSectionsList();
        assertEquals("2027-01-08", secciones.get(0).getStartDate());
        assertEquals("2027-03-14", secciones.get(0).getEndDate());
        assertFalse(secciones.get(1).hasStartDate());
        assertFalse(secciones.get(1).hasEndDate());
    }

    @Test
    void unGrupoSinHorarioViajaSinSlots() throws Exception {
        Grupo virtual = new Grupo("V", "C0", 30, 10, null, null, List.of());
        motor.cargar(1, new FotoCatalogo(Map.of("V", virtual), Map.of(), 0));
        var seccion = cargas.get(0).get(0).getSections(0);
        assertEquals("V", seccion.getSectionId());
        assertEquals(0, seccion.getSlotsCount());
        assertEquals(10, seccion.getAvailableSeats());
    }

    @Test
    void invalidArgumentEsCargaRechazadaYElRestoEsMotorNoDisponible() {
        errorDeCarga = Status.INVALID_ARGUMENT.withDescription("reglas repetidas");
        assertThrows(CargaRechazada.class, () -> motor.cargar(1, fotoDe(1, 1)));
        errorDeCarga = Status.UNAVAILABLE;
        assertThrows(MotorNoDisponible.class, () -> motor.cargar(1, fotoDe(1, 1)));
    }

    @Test
    void sinServidorLaCargaFallaComoMotorNoDisponible() {
        servidor.shutdownNow();
        assertThrows(MotorNoDisponible.class, () -> motor.cargar(1, fotoDe(1, 1)));
    }

    @Test
    void unSoloStreamAtiendeTodosLosEventosEnOrden() throws Exception {
        try (CanalDeCambios canal = motor.abrirCambios()) {
            Duration espera = Duration.ofSeconds(5);
            assertEquals(new RespuestaMotor.Ack(2), canal.enviar(2, new Cambio.CuposCambiados("A", 4), espera));
            assertEquals(new RespuestaMotor.Ack(3), canal.enviar(3, new Cambio.GrupoBorrado("B"), espera));
            assertEquals(new RespuestaMotor.Ack(4), canal.enviar(4, new Cambio.GrupoActualizado(grupo("C", "C0")), espera));
            assertTrue(canal.vivo());
        }
        assertEquals(1, streamsAbiertos.get());
        assertEquals(List.of(2L, 3L, 4L), eventos.stream().map(CatalogEvent::getSeq).toList());
        assertEquals(CatalogEvent.ChangeCase.SEATS_CHANGED, eventos.get(0).getChangeCase());
        assertEquals(4, eventos.get(0).getSeatsChanged().getAvailableSeats());
        assertEquals("B", eventos.get(1).getSectionRemoved().getSectionId());
        assertEquals("C", eventos.get(2).getSectionUpserted().getSection().getSectionId());
    }

    @Test
    void sePuedenEscribirVariosEventosSinEsperarYLasRespuestasLlegaranEnOrden() throws Exception {
        try (CanalDeCambios canal = motor.abrirCambios()) {
            assertTrue(canal.admiteEnVuelo());
            Duration espera = Duration.ofSeconds(5);
            for (long seq = 2; seq <= 6; seq++) {
                canal.enviarSinEsperar(seq, new Cambio.CuposCambiados("A", (int) seq));
            }
            assertEquals(List.of(2L, 3L, 4L, 5L, 6L), eventos.stream().map(CatalogEvent::getSeq).toList(),
                    "los cinco se escribieron sin leer ninguna respuesta");
            for (long seq = 2; seq <= 6; seq++) {
                assertEquals(new RespuestaMotor.Ack(seq), canal.esperarRespuesta(espera));
            }
            // enviar() sigue funcionando (escribe y espera) sobre el mismo stream.
            assertEquals(new RespuestaMotor.Ack(7), canal.enviar(7, new Cambio.GrupoBorrado("B"), espera));
        }
        assertEquals(1, streamsAbiertos.get());
    }

    @Test
    void conVariosEnVueloUnResyncLlegaEnSuLugarYLasRespuestasSiguenEnOrden() throws Exception {
        respuesta = e -> e.getSeq() == 3
                ? SyncStatus.newBuilder().setResyncRequired(ResyncRequired.newBuilder().setExpectedSeq(3).setReceivedSeq(3)).build()
                : SyncStatus.newBuilder().setAck(Ack.newBuilder().setSeq(e.getSeq())).build();
        try (CanalDeCambios canal = motor.abrirCambios()) {
            Duration espera = Duration.ofSeconds(5);
            for (long seq = 2; seq <= 4; seq++) {
                canal.enviarSinEsperar(seq, new Cambio.GrupoBorrado("B"));
            }
            assertEquals(new RespuestaMotor.Ack(2), canal.esperarRespuesta(espera));
            assertEquals(new RespuestaMotor.ResyncRequerido(3, 3), canal.esperarRespuesta(espera));
            assertEquals(new RespuestaMotor.Ack(4), canal.esperarRespuesta(espera));
        }
    }

    @Test
    void siElStreamSeCaeConEventosEnVueloLaEsperaFallaYLasSiguientesTambien() throws Exception {
        CanalDeCambios canal = motor.abrirCambios();
        canal.enviarSinEsperar(2, new Cambio.GrupoBorrado("B"));
        assertEquals(new RespuestaMotor.Ack(2), canal.esperarRespuesta(Duration.ofSeconds(5)));
        servidor.shutdownNow();
        servidor.awaitTermination();
        assertThrows(CanalCaido.class, () -> canal.esperarRespuesta(Duration.ofSeconds(5)));
        assertFalse(canal.vivo());
        assertThrows(CanalCaido.class, () -> canal.esperarRespuesta(Duration.ofSeconds(5)));
        assertThrows(CanalCaido.class, () -> canal.enviarSinEsperar(3, new Cambio.GrupoBorrado("B")));
    }

    @Test
    void traduceResyncYRechazo() throws Exception {
        try (CanalDeCambios canal = motor.abrirCambios()) {
            respuesta = e -> SyncStatus.newBuilder().setResyncRequired(
                    ResyncRequired.newBuilder().setExpectedSeq(1).setReceivedSeq(e.getSeq())).build();
            assertEquals(new RespuestaMotor.ResyncRequerido(1, 9),
                    canal.enviar(9, new Cambio.GrupoBorrado("B"), Duration.ofSeconds(5)));
            respuesta = e -> SyncStatus.newBuilder().setRejected(
                    Rejected.newBuilder().setSeq(e.getSeq()).setReason("franja inválida")).build();
            assertEquals(new RespuestaMotor.Rechazado(10, "franja inválida"),
                    canal.enviar(10, new Cambio.GrupoBorrado("B"), Duration.ofSeconds(5)));
        }
    }

    @Test
    void siElMotorNoRespondeElCanalSeDaPorCaido() throws Exception {
        callar = true;
        CanalDeCambios canal = motor.abrirCambios();
        CanalCaido caida = assertThrows(CanalCaido.class,
                () -> canal.enviar(2, new Cambio.GrupoBorrado("B"), Duration.ofMillis(100)));
        assertFalse(canal.vivo());
        assertTrue(caida.getMessage().contains("no respondió"));
        assertThrows(CanalCaido.class, () -> canal.enviar(3, new Cambio.GrupoBorrado("B"), Duration.ofMillis(100)));
    }

    @Test
    void siElServidorCaeSeDetectaYSePuedeAbrirOtroCanal() throws Exception {
        CanalDeCambios canal = motor.abrirCambios();
        assertInstanceOf(RespuestaMotor.Ack.class, canal.enviar(2, new Cambio.GrupoBorrado("B"), Duration.ofSeconds(5)));
        servidor.shutdownNow();
        servidor.awaitTermination();
        assertThrows(CanalCaido.class, () -> canal.enviar(3, new Cambio.GrupoBorrado("B"), Duration.ofSeconds(5)));
        assertFalse(canal.vivo());
    }
}
