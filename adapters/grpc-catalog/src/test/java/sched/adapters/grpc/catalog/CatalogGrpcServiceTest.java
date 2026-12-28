package sched.adapters.grpc.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.application.CatalogLogEntry;
import sched.application.CatalogReplica;
import sched.application.IngestCatalog;
import sched.application.IngestState;
import sched.proto.institution.v1.CatalogChunk;
import sched.proto.institution.v1.CatalogServiceGrpc;
import sched.proto.institution.v1.Course;
import sched.proto.institution.v1.EnrollmentRules;
import sched.proto.institution.v1.LoadCatalogResponse;
import sched.proto.institution.v1.Section;
import sched.proto.institution.v1.TimeSlot;
import sched.proto.institution.v1.Weekday;

/** El servicio de carga completa, por gRPC en proceso (sin red): conversión, acumulación y errores. */
class CatalogGrpcServiceTest {

    private final List<CatalogLogEntry> written = new ArrayList<>();
    private Server server;
    private ManagedChannel channel;
    private CatalogServiceGrpc.CatalogServiceStub stub;

    @BeforeEach
    void start() throws Exception {
        IngestCatalog ingest = new IngestCatalog(new IngestState(new CatalogReplica()), written::add);
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(new CatalogGrpcService(ingest)).build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        stub = CatalogServiceGrpc.newStub(channel);
    }

    @AfterEach
    void stop() throws Exception {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    private static Section section(String id, String course) {
        return Section.newBuilder().setSectionId(id).setCourseId(course).setCapacity(30).setAvailableSeats(10)
                .addSlots(TimeSlot.newBuilder().setDay(Weekday.WEEKDAY_MONDAY).setStartMinute(480).setEndMinute(600))
                .build();
    }

    /** Envía los bloques y devuelve la respuesta o el error con que terminó el stream. */
    private CompletableFuture<LoadCatalogResponse> load(CatalogChunk... chunks) {
        CompletableFuture<LoadCatalogResponse> result = new CompletableFuture<>();
        StreamObserver<CatalogChunk> request = stub.loadCatalog(new StreamObserver<>() {
            @Override
            public void onNext(LoadCatalogResponse value) {
                result.complete(value);
            }

            @Override
            public void onError(Throwable error) {
                result.completeExceptionally(error);
            }

            @Override
            public void onCompleted() {
            }
        });
        for (CatalogChunk chunk : chunks) {
            request.onNext(chunk);
        }
        request.onCompleted();
        return result;
    }

    @Test
    void aMultiChunkLoadIsWrittenOnceAndAnswersTheCount() throws Exception {
        LoadCatalogResponse response = load(
                CatalogChunk.newBuilder().setSeq(7).addSections(section("S1", "MAT")).build(),
                CatalogChunk.newBuilder().setSeq(7).addSections(section("S2", "MAT"))
                        .addCourses(Course.newBuilder().setCourseId("MAT").setCredits(3))
                        .setRules(EnrollmentRules.newBuilder().setMaxCredits(18)).build())
                .get(5, TimeUnit.SECONDS);

        assertEquals(7, response.getSeq());
        assertEquals(2, response.getSectionsLoaded());
        assertEquals(1, written.size());
        CatalogLogEntry.Snapshot snapshot = assertInstanceOf(CatalogLogEntry.Snapshot.class, written.getFirst());
        assertEquals(7, snapshot.seq());
        assertEquals(2, snapshot.sections().size());
        assertEquals(1, snapshot.courses().size());
        assertEquals(18, snapshot.rules().maxCredits());
    }

    @Test
    void aGroupWithoutSlotsIsLoadedAsIs() throws Exception {
        LoadCatalogResponse response = load(CatalogChunk.newBuilder().setSeq(1)
                .addSections(section("V1", "MAT").toBuilder().clearSlots()).build())
                .get(5, TimeUnit.SECONDS);

        assertEquals(1, response.getSectionsLoaded());
        CatalogLogEntry.Snapshot snapshot = assertInstanceOf(CatalogLogEntry.Snapshot.class, written.getFirst());
        assertTrue(snapshot.sections().getFirst().section().slots().isEmpty());
        assertEquals(10, snapshot.sections().getFirst().available());
    }

    private static Status.Code codeOf(Throwable error) {
        return ((StatusRuntimeException) error).getStatus().getCode();
    }

    @Test
    void anEmptyLoadIsInvalidArgumentAndWritesNothing() {
        var error = assertThrowsExecution(load());
        assertEquals(Status.Code.INVALID_ARGUMENT, codeOf(error));
        assertTrue(written.isEmpty());
    }

    @Test
    void chunksWithDifferentSeqAreRejectedWithoutWriting() {
        var error = assertThrowsExecution(load(
                CatalogChunk.newBuilder().setSeq(1).addSections(section("S1", "MAT")).build(),
                CatalogChunk.newBuilder().setSeq(2).addSections(section("S2", "MAT")).build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, codeOf(error));
        assertTrue(written.isEmpty());
    }

    @Test
    void repeatedRulesAreRejected() {
        var rules = EnrollmentRules.newBuilder().setMaxCredits(18);
        var error = assertThrowsExecution(load(
                CatalogChunk.newBuilder().setSeq(1).setRules(rules).build(),
                CatalogChunk.newBuilder().setSeq(1).setRules(rules).build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, codeOf(error));
        assertTrue(written.isEmpty());
    }

    private static Throwable assertThrowsExecution(CompletableFuture<?> future) {
        var thrown = org.junit.jupiter.api.Assertions.assertThrows(
                java.util.concurrent.ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        return thrown.getCause();
    }
}
