package sched.adapters.grpc.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sched.application.ApplyLogEntry;
import sched.application.CatalogLogEntry;
import sched.application.CatalogReplica;
import sched.application.IngestCatalog;
import sched.application.IngestCatalogEvent;
import sched.application.IngestState;
import sched.application.PortException;
import sched.application.ports.CatalogLog;
import sched.domain.CourseId;
import sched.domain.Section;
import sched.domain.SectionId;
import sched.domain.SectionSeats;
import sched.domain.TimeSlot;
import sched.domain.Weekday;
import sched.proto.institution.v1.CatalogEvent;
import sched.proto.institution.v1.CatalogEventsServiceGrpc;
import sched.proto.institution.v1.SeatsChanged;
import sched.proto.institution.v1.SectionRemoved;
import sched.proto.institution.v1.SyncStatus;

/** El servicio de cambios incrementales, por gRPC en proceso: una respuesta por evento y en orden. */
class CatalogEventsGrpcServiceTest {

    private final CatalogReplica replica = new CatalogReplica();
    private final IngestState state = new IngestState(replica);
    /** El historial aplica cada entrada a la réplica, como lo hace la instancia real al leerlo. */
    private final CatalogLog log = entry -> {
        try {
            new ApplyLogEntry(replica).execute(entry);
        } catch (sched.application.AppException e) {
            throw new PortException(PortException.Kind.INVALID_DATA, e.getMessage());
        }
    };
    private final BlockingQueue<SyncStatus> responses = new LinkedBlockingQueue<>();
    private Server server;
    private ManagedChannel channel;
    private StreamObserver<CatalogEvent> request;

    @BeforeEach
    void start() throws Exception {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor()
                .addService(new CatalogEventsGrpcService(new IngestCatalogEvent(state, log))).build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        request = CatalogEventsServiceGrpc.newStub(channel).syncChanges(new StreamObserver<>() {
            @Override
            public void onNext(SyncStatus value) {
                responses.add(value);
            }

            @Override
            public void onError(Throwable error) {
            }

            @Override
            public void onCompleted() {
            }
        });
    }

    @AfterEach
    void stop() throws Exception {
        channel.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(5, TimeUnit.SECONDS);
    }

    private void loadCatalog(long seq) throws Exception {
        Section section = new Section(new SectionId("S1"), new CourseId("MAT"),
                List.of(TimeSlot.of(Weekday.MONDAY, 480, 600).orElseThrow()), 30);
        new IngestCatalog(state, log).execute(seq, List.of(new SectionSeats(section, 10)));
    }

    private SyncStatus next() throws Exception {
        SyncStatus status = responses.poll(5, TimeUnit.SECONDS);
        assertTrue(status != null, "el servicio no respondió");
        return status;
    }

    private static CatalogEvent seats(long seq, String section, int available) {
        return CatalogEvent.newBuilder().setSeq(seq)
                .setSeatsChanged(SeatsChanged.newBuilder().setSectionId(section).setAvailableSeats(available)).build();
    }

    @Test
    void anEventInOrderIsAcknowledgedWithItsSeq() throws Exception {
        loadCatalog(1);
        request.onNext(seats(2, "S1", 4));
        SyncStatus status = next();
        assertTrue(status.hasAck());
        assertEquals(2, status.getAck().getSeq());
    }

    @Test
    void anUpsertedGroupWithoutSlotsReachesTheReplica() throws Exception {
        loadCatalog(1);
        var group = sched.proto.institution.v1.Section.newBuilder()
                .setSectionId("V1").setCourseId("MAT").setCapacity(30).setAvailableSeats(8);
        request.onNext(CatalogEvent.newBuilder().setSeq(2)
                .setSectionUpserted(sched.proto.institution.v1.SectionUpserted.newBuilder().setSection(group))
                .build());
        assertTrue(next().hasAck());
        replica.read((catalog, stale) -> {
            assertTrue(catalog.sectionOf(new SectionId("V1")).orElseThrow().slots().isEmpty());
            assertEquals(8, catalog.available(new SectionId("V1")).orElseThrow());
            return null;
        });
    }

    @Test
    void aGapAsksForAResyncWithTheExpectedAndReceivedSeq() throws Exception {
        loadCatalog(1);
        request.onNext(seats(5, "S1", 4));
        SyncStatus status = next();
        assertTrue(status.hasResyncRequired());
        assertEquals(2, status.getResyncRequired().getExpectedSeq());
        assertEquals(5, status.getResyncRequired().getReceivedSeq());
    }

    @Test
    void withoutAPriorFullLoadItAsksForAResyncFromZero() throws Exception {
        request.onNext(seats(1, "S1", 4));
        SyncStatus status = next();
        assertTrue(status.hasResyncRequired());
        assertEquals(0, status.getResyncRequired().getExpectedSeq());
    }

    @Test
    void anEventWithoutAChangeIsRejectedWithItsSeq() throws Exception {
        loadCatalog(1);
        request.onNext(CatalogEvent.newBuilder().setSeq(2).build());
        SyncStatus status = next();
        assertTrue(status.hasRejected());
        assertEquals(2, status.getRejected().getSeq());
    }

    @Test
    void eachEventGetsOneResponseInOrder() throws Exception {
        loadCatalog(1);
        request.onNext(seats(2, "S1", 4));
        request.onNext(CatalogEvent.newBuilder().setSeq(3)
                .setSectionRemoved(SectionRemoved.newBuilder().setSectionId("S1")).build());
        assertEquals(2, next().getAck().getSeq());
        assertEquals(3, next().getAck().getSeq());
    }
}
