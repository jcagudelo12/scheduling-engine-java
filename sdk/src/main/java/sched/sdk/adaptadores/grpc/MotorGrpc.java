package sched.sdk.adaptadores.grpc;

import io.grpc.ChannelCredentials;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.TlsChannelCredentials;
import io.grpc.stub.ClientCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import sched.proto.institution.v1.CatalogChunk;
import sched.proto.institution.v1.CatalogEvent;
import sched.proto.institution.v1.CatalogEventsServiceGrpc;
import sched.proto.institution.v1.CatalogServiceGrpc;
import sched.proto.institution.v1.Course;
import sched.proto.institution.v1.EnrollmentRules;
import sched.proto.institution.v1.LoadCatalogResponse;
import sched.proto.institution.v1.Section;
import sched.proto.institution.v1.SectionRemoved;
import sched.proto.institution.v1.SectionUpserted;
import sched.proto.institution.v1.SeatsChanged;
import sched.proto.institution.v1.SyncStatus;
import sched.proto.institution.v1.TimeSlot;
import sched.proto.institution.v1.Weekday;
import sched.sdk.aplicacion.CanalDeCambios;
import sched.sdk.aplicacion.Motor;
import sched.sdk.aplicacion.RespuestaMotor;
import sched.sdk.dominio.Cambio;
import sched.sdk.dominio.FotoCatalogo;
import sched.sdk.dominio.Franja;
import sched.sdk.dominio.Grupo;

/**
 * El motor por gRPC: {@code LoadCatalog} (carga completa en bloques) y {@code SyncChanges} (un stream que se queda
 * abierto). Solo usa las clases generadas de proto/, nunca el dominio del motor.
 */
public final class MotorGrpc implements Motor {

    private final ManagedChannel canal;
    private final int gruposPorBloque;
    private final Duration esperaCarga;

    public MotorGrpc(ManagedChannel canal, int gruposPorBloque, Duration esperaCarga) {
        this.canal = canal;
        this.gruposPorBloque = Math.max(1, gruposPorBloque);
        this.esperaCarga = esperaCarga;
    }

    /** {@code destino}: host:puerto del puerto de ingesta del motor, con o sin {@code http://}. */
    public static MotorGrpc crear(String destino, ChannelCredentials credenciales, int gruposPorBloque,
                                  Duration esperaCarga) {
        ManagedChannel canal = Grpc.newChannelBuilder(destino.replaceFirst("^https?://", ""), credenciales).build();
        return new MotorGrpc(canal, gruposPorBloque, esperaCarga);
    }

    /** mTLS, como lo exige la ingesta: certificado y llave (PKCS#8) del cliente, y la CA que firmó el servidor. */
    public static ChannelCredentials tlsMutuo(Path certificado, Path llave, Path ca) throws IOException {
        return TlsChannelCredentials.newBuilder()
                .keyManager(certificado.toFile(), llave.toFile())
                .trustManager(ca.toFile())
                .build();
    }

    /** Sin TLS: solo para un motor con {@code SCHED_GRPC_TLS=disabled} (pruebas y bancos de prueba). */
    public static ChannelCredentials sinTls() {
        return InsecureChannelCredentials.create();
    }

    // ---- Carga completa ----

    @Override
    public void cargar(long seq, FotoCatalogo foto) throws MotorNoDisponible, CargaRechazada {
        CompletableFuture<LoadCatalogResponse> resultado = new CompletableFuture<>();
        StreamObserver<CatalogChunk> bloques = CatalogServiceGrpc.newStub(canal).loadCatalog(new StreamObserver<>() {
            @Override
            public void onNext(LoadCatalogResponse respuesta) {
                resultado.complete(respuesta);
            }

            @Override
            public void onError(Throwable error) {
                resultado.completeExceptionally(error);
            }

            @Override
            public void onCompleted() {
            }
        });
        try {
            for (CatalogChunk bloque : bloques(seq, foto)) {
                if (resultado.isDone()) {
                    break; // El motor ya respondió (con error): no tiene sentido seguir enviando.
                }
                bloques.onNext(bloque);
            }
            if (!resultado.isDone()) {
                bloques.onCompleted();
            }
        } catch (RuntimeException e) {
            // El stream falló mientras se enviaba: el motivo real llega por resultado.
            resultado.completeExceptionally(e);
        }
        try {
            resultado.get(esperaCarga.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            ((ClientCallStreamObserver<CatalogChunk>) bloques).cancel("sin respuesta a la carga", null);
            throw new MotorNoDisponible("el motor no respondió a la carga en " + esperaCarga.toSeconds() + " s", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MotorNoDisponible("carga interrumpida", e);
        } catch (ExecutionException e) {
            Status estado = Status.fromThrowable(e.getCause());
            if (estado.getCode() == Status.Code.INVALID_ARGUMENT) {
                throw new CargaRechazada(estado.getDescription() == null ? "INVALID_ARGUMENT" : estado.getDescription(), e);
            }
            throw new MotorNoDisponible(estado.getCode() + (estado.getDescription() == null ? "" : ": " + estado.getDescription()), e);
        }
    }

    /**
     * Parte la foto en bloques con el mismo {@code seq}: los grupos (y las asignaturas) repartidos en trozos de
     * {@code gruposPorBloque}, y las reglas una sola vez, en el primero (repetirlas es INVALID_ARGUMENT).
     */
    List<CatalogChunk> bloques(long seq, FotoCatalogo foto) {
        List<Grupo> grupos = List.copyOf(foto.gruposOrdenados().values());
        List<Map.Entry<String, Integer>> cursos = foto.creditos().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList();
        int total = Math.max(1, Math.max(grupos.size(), cursos.size()));
        List<CatalogChunk> resultado = new java.util.ArrayList<>();
        for (int desde = 0; desde < total; desde += gruposPorBloque) {
            CatalogChunk.Builder bloque = CatalogChunk.newBuilder().setSeq(seq);
            for (Grupo g : trozo(grupos, desde)) {
                bloque.addSections(seccion(g));
            }
            for (Map.Entry<String, Integer> c : trozo(cursos, desde)) {
                bloque.addCourses(Course.newBuilder().setCourseId(c.getKey()).setCredits(c.getValue()));
            }
            if (desde == 0) {
                bloque.setRules(EnrollmentRules.newBuilder().setMaxCredits(foto.maxCreditos()));
            }
            resultado.add(bloque.build());
        }
        return resultado;
    }

    private <T> List<T> trozo(List<T> items, int desde) {
        int inicio = Math.min(items.size(), desde);
        return items.subList(inicio, Math.min(items.size(), inicio + gruposPorBloque));
    }

    static Section seccion(Grupo g) {
        Section.Builder s = Section.newBuilder()
                .setSectionId(g.id())
                .setCourseId(g.curso())
                .setCapacity(g.cupo())
                .setAvailableSeats(g.cuposLibres());
        for (Franja f : g.franjas()) {
            s.addSlots(TimeSlot.newBuilder()
                    .setDay(Weekday.forNumber(f.dia()))
                    .setStartMinute(f.inicio())
                    .setEndMinute(f.fin()));
        }
        if (g.jornada() != null) {
            s.setShift(g.jornada());
        }
        if (g.sede() != null) {
            s.setCampus(g.sede());
        }
        if (g.fechaInicio() != null && g.fechaFin() != null) {
            s.setStartDate(g.fechaInicio().toString()).setEndDate(g.fechaFin().toString());   // AAAA-MM-DD
        }
        return s.build();
    }

    // ---- Cambios ----

    @Override
    public CanalDeCambios abrirCambios() {
        return new Canal();
    }

    @Override
    public void close() {
        canal.shutdown();
        try {
            if (!canal.awaitTermination(5, TimeUnit.SECONDS)) {
                canal.shutdownNow();
            }
        } catch (InterruptedException e) {
            canal.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Un stream {@code SyncChanges}: las respuestas llegan a una cola, en el orden de los eventos, y {@code enviar} (o
     * {@code esperarRespuesta}) toma la siguiente.
     */
    private final class Canal implements CanalDeCambios {

        /** Marca de fin del stream en la cola (con su causa). */
        private record Fin(Throwable causa) {
        }

        private final LinkedBlockingQueue<Object> respuestas = new LinkedBlockingQueue<>();
        private final StreamObserver<CatalogEvent> eventos;
        private volatile boolean vivo = true;

        Canal() {
            this.eventos = CatalogEventsServiceGrpc.newStub(canal).syncChanges(new StreamObserver<>() {
                @Override
                public void onNext(SyncStatus estado) {
                    respuestas.add(estado);
                }

                @Override
                public void onError(Throwable error) {
                    vivo = false;
                    respuestas.add(new Fin(error));
                }

                @Override
                public void onCompleted() {
                    vivo = false;
                    respuestas.add(new Fin(null));
                }
            });
        }

        @Override
        public synchronized RespuestaMotor enviar(long seq, Cambio cambio, Duration espera) throws CanalCaido {
            enviarSinEsperar(seq, cambio);
            return esperarRespuesta(espera);
        }

        @Override
        public boolean admiteEnVuelo() {
            return true;
        }

        /** Escribe el evento y vuelve: {@code onNext} del cliente no espera al servidor (la ventana la acota el sincronizador). */
        @Override
        public synchronized void enviarSinEsperar(long seq, Cambio cambio) throws CanalCaido {
            if (!vivo) {
                throw new CanalCaido("el stream ya estaba cerrado", null);
            }
            try {
                eventos.onNext(evento(seq, cambio));
            } catch (RuntimeException e) {
                cancelar("error al enviar");
                throw new CanalCaido("error al enviar el evento: " + e.getMessage(), e);
            }
        }

        @Override
        public synchronized RespuestaMotor esperarRespuesta(Duration espera) throws CanalCaido {
            try {
                Object respuesta = respuestas.poll(espera.toMillis(), TimeUnit.MILLISECONDS);
                if (respuesta == null) {
                    // Un Ack tardío llegaría desordenado: el stream ya no sirve.
                    cancelar("sin respuesta en " + espera.toSeconds() + " s");
                    throw new CanalCaido("el motor no respondió en " + espera.toSeconds() + " s", null);
                }
                if (respuesta instanceof Fin fin) {
                    // Se vuelve a dejar la marca: cualquier espera posterior también debe fallar.
                    respuestas.add(fin);
                    throw new CanalCaido(fin.causa() == null ? "el motor cerró el stream" : Status.fromThrowable(fin.causa()).toString(), fin.causa());
                }
                return traducir((SyncStatus) respuesta);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancelar("interrumpido");
                throw new CanalCaido("interrumpido", e);
            }
        }

        @Override
        public boolean vivo() {
            return vivo;
        }

        @Override
        public void close() {
            if (vivo) {
                vivo = false;
                try {
                    eventos.onCompleted();
                } catch (RuntimeException ignorada) {
                    // El stream ya estaba roto: nada que cerrar.
                }
            }
        }

        private void cancelar(String motivo) {
            vivo = false;
            try {
                ((ClientCallStreamObserver<CatalogEvent>) eventos).cancel(motivo, null);
            } catch (RuntimeException ignorada) {
                // Ya terminado.
            }
        }
    }

    private static CatalogEvent evento(long seq, Cambio cambio) {
        CatalogEvent.Builder e = CatalogEvent.newBuilder().setSeq(seq);
        switch (cambio) {
            case Cambio.CuposCambiados c -> e.setSeatsChanged(
                    SeatsChanged.newBuilder().setSectionId(c.id()).setAvailableSeats(c.cuposLibres()));
            case Cambio.GrupoActualizado c -> e.setSectionUpserted(
                    SectionUpserted.newBuilder().setSection(seccion(c.grupo())));
            case Cambio.GrupoBorrado c -> e.setSectionRemoved(SectionRemoved.newBuilder().setSectionId(c.id()));
        }
        return e.build();
    }

    private static RespuestaMotor traducir(SyncStatus estado) {
        return switch (estado.getStatusCase()) {
            case ACK -> new RespuestaMotor.Ack(estado.getAck().getSeq());
            case RESYNC_REQUIRED -> new RespuestaMotor.ResyncRequerido(
                    estado.getResyncRequired().getExpectedSeq(), estado.getResyncRequired().getReceivedSeq());
            case REJECTED -> new RespuestaMotor.Rechazado(estado.getRejected().getSeq(), estado.getRejected().getReason());
            case STATUS_NOT_SET -> new RespuestaMotor.Rechazado(0, "respuesta vacía del motor");
        };
    }
}
