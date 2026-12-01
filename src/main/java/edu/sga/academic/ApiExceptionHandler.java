package edu.sga.academic;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handle(ResponseStatusException exception) {
        String reason = exception.getReason() == null ? "REQUEST_FAILED|No fue posible completar la solicitud." : exception.getReason();
        String[] parts = reason.split("\\|", 2);
        HttpStatus status = HttpStatus.valueOf(exception.getStatusCode().value());
        return ResponseEntity.status(status).body(Map.of("code", parts[0], "message", parts.length > 1 ? parts[1] : parts[0]));
    }
}
