package edu.sga.academic;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handle(ResponseStatusException exception) {
        String reason = exception.getReason() == null ? "REQUEST_FAILED|No fue posible completar la solicitud." : exception.getReason();
        String[] parts = reason.split("\\|", 2);
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        return ResponseEntity.status(status).body(Map.of("code", parts[0], "message", parts.length > 1 ? parts[1] : parts[0]));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String,String>> unexpected(Exception exception) {
        log.error("Unhandled academic API error", exception);
        return ResponseEntity.internalServerError().body(Map.of("code","INTERNAL_ERROR","message","Ocurrió un error interno."));
    }
}
