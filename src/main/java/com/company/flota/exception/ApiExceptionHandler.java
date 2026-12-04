package com.company.flota.exception;

import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Traduce las excepciones de negocio, de validación y de autenticación a respuestas HTTP
 * (ProblemDetail, RFC 9457).
 *
 * No hay un handler genérico para Exception a propósito: AccessDeniedException (@PreAuthorize)
 * debe seguir llegando a Spring Security para que responda 403, y los errores inesperados
 * deben seguir siendo 500 en lugar de ocultarse.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException ex) {
        // Mensaje fijo: no se revela si falló el usuario o la contraseña
        return problem(HttpStatus.UNAUTHORIZED, "No autorizado", "Credenciales inválidas");
    }

    /** 429 con Retry-After (segundos); el detalle dice cuántos minutos esperar y la app lo enseña tal cual. */
    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ResponseEntity<ProblemDetail> handleTooManyLoginAttempts(TooManyLoginAttemptsException ex) {
        long seconds = Math.max(1, ex.getRetryAfter().toSeconds() + (ex.getRetryAfter().toNanosPart() > 0 ? 1 : 0));
        long minutes = (seconds + 59) / 60;
        ProblemDetail problem = problem(HttpStatus.TOO_MANY_REQUESTS, "Demasiados intentos",
                "Demasiados intentos fallidos. Vuelve a intentarlo en " + minutes + (minutes == 1 ? " minuto." : " minutos."));
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(problem);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Recurso no encontrado", ex.getMessage());
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ProblemDetail handleDuplicate(DuplicateResourceException ex) {
        return problem(HttpStatus.CONFLICT, "Recurso duplicado", ex.getMessage());
    }

    @ExceptionHandler(ResourceInUseException.class)
    public ProblemDetail handleInUse(ResourceInUseException ex) {
        return problem(HttpStatus.CONFLICT, "Recurso en uso", ex.getMessage());
    }

    @ExceptionHandler(InvalidStateException.class)
    public ProblemDetail handleInvalidState(InvalidStateException ex) {
        return problem(HttpStatus.CONFLICT, "Estado no válido", ex.getMessage());
    }

    @ExceptionHandler(InvalidKilometersException.class)
    public ProblemDetail handleInvalidKilometers(InvalidKilometersException ex) {
        return problem(HttpStatus.CONFLICT, "Kilómetros no válidos", ex.getMessage());
    }

    /** JSON mal formado o con valores fuera de lo permitido (p. ej. un enum desconocido). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException ex) {
        // Sin el detalle del parser: solo se dice qué revisar
        return problem(HttpStatus.BAD_REQUEST, "Cuerpo no válido",
                "El cuerpo de la petición no se puede leer: revisa el formato y los valores permitidos");
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ProblemDetail handleInvalidRequest(InvalidRequestException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Datos no válidos", ex.getMessage());
    }

    /** Falta un parámetro obligatorio de la query (p. ej. ?from= en el cuadrante). */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ProblemDetail handleMissingParameter(MissingServletRequestParameterException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Datos no válidos", "Falta el parámetro '" + ex.getParameterName() + "'");
    }

    /** Falta una parte de un multipart (p. ej. una de las fotos del parte o de la devolución): casi siempre, una app sin actualizar. */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ProblemDetail handleMissingPart(MissingServletRequestPartException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Datos no válidos",
                "Falta la parte '" + ex.getRequestPartName() + "' de la petición. Si es un parte de vehículo o su devolución, "
                        + "actualiza la app: el parte lleva las cuatro fotos del exterior y la devolución, la del cuentakilómetros");
    }

    /**
     * Un fichero (o la petición entera) supera el máximo de application.yaml: 10 MB por foto. La app reduce cada foto
     * antes de subirla (unos 0,4 MB), así que esto solo salta con un cliente que no lo hace.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        return problem(HttpStatus.valueOf(413), "Archivo demasiado grande",
                "Una de las fotos pesa más de 10 MB. Hazla de nuevo con menos resolución");
    }

    /** Un parámetro de ruta o de query con un formato que no corresponde (una fecha mal escrita, un enum desconocido). */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleParameterTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Datos no válidos",
                "El parámetro '" + ex.getName() + "' no tiene un valor válido");
    }

    @ExceptionHandler(InvalidFileException.class)
    public ProblemDetail handleInvalidFile(InvalidFileException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Archivo no válido", ex.getMessage());
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ProblemDetail handleInvalidRefreshToken(InvalidRefreshTokenException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "No autorizado", ex.getMessage());
    }

    /** Cuerpo JSON que incumple las restricciones de un DTO (@Valid @RequestBody): errors = {campo: mensaje}. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleBodyValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Datos no válidos",
                "La petición contiene datos no válidos");
        problem.setProperty("errors", errors);
        return problem;
    }

    /** Parámetros de ruta o de query que incumplen sus restricciones (p. ej. @RequestParam @Min). */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail handleParameterValidation(HandlerMethodValidationException ex) {
        List<String> errors = ex.getAllErrors().stream()
                .map(MessageSourceResolvable::getDefaultMessage)
                .filter(Objects::nonNull)
                .toList();
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Datos no válidos",
                "La petición contiene parámetros no válidos");
        problem.setProperty("errors", errors);
        return problem;
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
