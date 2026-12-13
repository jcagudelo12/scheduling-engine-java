package sched.adapters.http;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import sched.adapters.http.CombinationsController.CreditLimitErrorDto;
import sched.adapters.http.CombinationsController.InvalidRequestDto;
import sched.application.AppException;
import sched.application.PortException;

/** Respuestas de error compartidas por los controladores de consulta. */
final class HttpErrors {

    private HttpErrors() {
    }

    /** Cuerpo del 401: igual para todo motivo, para no dar pistas a quien prueba tokens. */
    static final String UNAUTHORIZED_BODY = "{\"error\":\"unauthorized\"}";

    static ResponseEntity<InvalidRequestDto> invalidRequest(String message) {
        return ResponseEntity.badRequest().body(new InvalidRequestDto("invalid_request", message));
    }

    /** 413: el cuerpo supera {@code SCHED_MAX_BODY_BYTES}. */
    static ResponseEntity<InvalidRequestDto> payloadTooLarge(long maxBytes) {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
                .body(new InvalidRequestDto("payload_too_large", payloadTooLargeMessage(maxBytes)));
    }

    static String payloadTooLargeMessage(long maxBytes) {
        return "el cuerpo de la solicitud supera el máximo de " + maxBytes + " bytes";
    }

    static ResponseEntity<CreditLimitErrorDto> creditLimit(AppException.CreditLimitExceeded error) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                .body(new CreditLimitErrorDto("credit_limit_exceeded", error.totalCredits(), error.maxCredits()));
    }

    /**
     * Errores de los casos de uso sin cuerpo propio. Los 5xx llevan un mensaje fijo: el de la excepción es interno
     * (puede traer detalles del catálogo o del bus) y no se entrega al cliente.
     */
    static ResponseEntity<InvalidRequestDto> general(AppException error) {
        return switch (error) {
            case AppException.CatalogUnavailable e -> serviceUnavailable();
            case AppException.PortFailure e when e.kind() == PortException.Kind.UNAVAILABLE -> serviceUnavailable();
            case AppException.PortFailure e -> internalError();
            case AppException.SequenceGap e -> internalError();
            case AppException.CreditLimitExceeded e ->
                    ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                            .body(new InvalidRequestDto("credit_limit_exceeded", e.getMessage()));
            case AppException.InvalidSelection e -> invalidRequest(e.getMessage());
        };
    }

    private static ResponseEntity<InvalidRequestDto> serviceUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new InvalidRequestDto(
                "service_unavailable", "el servicio no está disponible por ahora; inténtelo de nuevo en un momento"));
    }

    private static ResponseEntity<InvalidRequestDto> internalError() {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new InvalidRequestDto("internal_error", "error interno del servidor"));
    }
}
