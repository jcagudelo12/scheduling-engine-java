package sched.adapters.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import sched.application.AppException;
import sched.application.PortException;

/** Los errores de los casos de uso salen como JSON y los 5xx no filtran el mensaje interno. */
class HttpExceptionHandlerTest {

    private final HttpExceptionHandler handler = new HttpExceptionHandler();

    @Test
    void catalogNotLoadedIs503WithAFixedJsonBody() {
        var answer = handler.handle(new AppException.CatalogUnavailable());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, answer.getStatusCode());
        assertEquals("service_unavailable", answer.getBody().error());
    }

    @Test
    void portFailuresKeepTheirStatusAndHideTheInternalMessage() {
        var secret = "nats://interno:4222 rechazo la conexion";
        var unavailable = handler.handle(
                new AppException.PortFailure(new PortException(PortException.Kind.UNAVAILABLE, secret)));
        var broken = handler.handle(
                new AppException.PortFailure(new PortException(PortException.Kind.INVALID_DATA, secret)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatusCode());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, broken.getStatusCode());
        assertEquals("internal_error", broken.getBody().error());
        assertFalse(unavailable.getBody().message().contains("nats"));
        assertFalse(broken.getBody().message().contains("nats"));
    }

    @Test
    void invalidSelectionIs400WithItsOwnMessage() {
        var answer = handler.handle(new AppException.InvalidSelection("curso no pedido"));
        assertEquals(HttpStatus.BAD_REQUEST, answer.getStatusCode());
        assertEquals("curso no pedido", answer.getBody().message());
    }
}
