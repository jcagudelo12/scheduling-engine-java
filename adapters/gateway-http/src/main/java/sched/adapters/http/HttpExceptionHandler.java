package sched.adapters.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import sched.adapters.http.CombinationsController.CreditLimitErrorDto;
import sched.adapters.http.CombinationsController.InvalidRequestDto;
import sched.adapters.http.CombinationsController.InvalidRequestException;
import sched.application.AppException;

/**
 * Errores comunes a todos los endpoints. Lectura del cuerpo: JSON mal formado, cuerpo
 * ausente o campos con el tipo equivocado son {@code 400} (no {@code 500}); un cuerpo que supera
 * el máximo es {@code 413}. Casos de uso ({@link AppException}): 400, 422, 503 o 500, siempre con cuerpo JSON
 * {@code {"error","message"}} (el 422 por créditos añade los totales) y sin el mensaje interno en los 5xx. Debe registrarse como bean (ver {@code EngineConfig}).
 */
@RestControllerAdvice
public class HttpExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(HttpExceptionHandler.class);

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<InvalidRequestDto> handleUnreadable(HttpMessageNotReadableException error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof BodyTooLargeException tooLarge) {
                return HttpErrors.payloadTooLarge(tooLarge.maxBytes());
            }
        }
        return HttpErrors.invalidRequest(
                "el cuerpo no es un JSON válido, falta, o algún campo tiene un tipo incorrecto "
                        + "(se espera un objeto con strings, listas y números según corresponda)");
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<InvalidRequestDto> handleInvalidRequest(InvalidRequestException error) {
        return HttpErrors.invalidRequest(error.getMessage());
    }

    /** Selección con un curso no pedido o un grupo de otro curso: 400. */
    @ExceptionHandler(AppException.InvalidSelection.class)
    public ResponseEntity<InvalidRequestDto> handleInvalidSelection(AppException.InvalidSelection error) {
        return HttpErrors.invalidRequest(error.getMessage());
    }

    /** Más específico que el manejador general: Spring elige este para el tope de créditos. */
    @ExceptionHandler(AppException.CreditLimitExceeded.class)
    public ResponseEntity<CreditLimitErrorDto> handleCreditLimit(AppException.CreditLimitExceeded error) {
        return HttpErrors.creditLimit(error);
    }

    @ExceptionHandler(AppException.class)
    public ResponseEntity<InvalidRequestDto> handle(AppException error) {
        ResponseEntity<InvalidRequestDto> answer = HttpErrors.general(error);
        if (answer.getStatusCode().is5xxServerError()) {
            // Solo el tipo: el mensaje puede traer datos internos (ver HttpErrors.general).
            log.warn("solicitud fallida con {}: {}", answer.getStatusCode().value(), error.getClass().getSimpleName());
        }
        return answer;
    }
}
