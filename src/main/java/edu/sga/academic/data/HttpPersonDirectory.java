package edu.sga.academic.data;

import edu.sga.academic.ServiceHttpClient;
import edu.sga.academic.domain.AcademicException;
import edu.sga.academic.domain.AcademicException.Kind;
import edu.sga.academic.domain.PersonDirectory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Consulta de personas en el servicio de personas, con token entre servicios. */
@Component
public class HttpPersonDirectory implements PersonDirectory {
    /** Tope de identificadores por petición: acota la URL y el coste de la consulta. */
    static final int BATCH_SIZE = 100;
    private static final int MIN_TOKEN_LENGTH = 32;

    @Override
    @SuppressWarnings("unchecked")
    public Person person(long personId) {
        Credentials credentials = credentials();
        try {
            Map<String, Object> result = ServiceHttpClient.create(credentials.url()).get()
                    .uri("/v1/people/{id}", personId)
                    .header("X-SGA-Service-Token", credentials.token()).retrieve().body(Map.class);
            if (result == null) throw unavailable("No fue posible validar la persona.");
            return toPerson(personId, result);
        } catch (RestClientResponseException failed) {
            if (failed.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new AcademicException(Kind.NOT_FOUND, "PERSON_NOT_FOUND", "No se encontró la persona.");
            }
            throw unavailable("No fue posible validar la persona.");
        } catch (RestClientException unreachable) {
            throw unavailable("No fue posible validar la persona.");
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, String> namesOf(List<String> personIds) {
        Map<String, String> result = new HashMap<>();
        if (personIds.isEmpty()) return result;
        Credentials credentials = credentials();
        try {
            for (int start = 0; start < personIds.size(); start += BATCH_SIZE) {
                List<String> batch = personIds.subList(start, Math.min(start + BATCH_SIZE, personIds.size()));
                Map<String, Object> response = ServiceHttpClient.create(credentials.url()).get()
                        .uri(builder -> builder.path("/v1/people/internal/batch")
                                .queryParam("personIds", String.join(",", batch)).build())
                        .header("X-SGA-Service-Token", credentials.token()).retrieve().body(Map.class);
                if (response != null && response.get("items") instanceof List<?> items) {
                    for (Object value : items) {
                        if (value instanceof Map<?, ?> row) {
                            result.put(String.valueOf(row.get("personId")),
                                    (text(row.get("firstNames")) + " " + text(row.get("lastNames"))).trim());
                        }
                    }
                }
            }
            return result;
        } catch (RestClientException unreachable) {
            throw unavailable("No fue posible cargar los nombres de la lista.");
        }
    }

    private static Person toPerson(long personId, Map<String, Object> row) {
        return new Person(personId, text(row.get("status")), text(row.get("category")),
                text(row.get("firstNames")), text(row.get("lastNames")));
    }

    private static Credentials credentials() {
        String url = System.getenv().getOrDefault("PEOPLE_SERVICE_URL", "http://people-service:3000");
        String token = System.getenv().getOrDefault("SERVICE_API_TOKEN", "");
        if (token.length() < MIN_TOKEN_LENGTH) throw unavailable("No fue posible validar la persona.");
        return new Credentials(url, token);
    }

    private static AcademicException unavailable(String message) {
        return new AcademicException(Kind.UNAVAILABLE, "PEOPLE_SERVICE_UNAVAILABLE", message);
    }

    private static String text(Object value) { return value == null ? "" : String.valueOf(value); }

    private record Credentials(String url, String token) {}
}
