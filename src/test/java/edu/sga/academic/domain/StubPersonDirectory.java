package edu.sga.academic.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Directorio de personas simulado; puede declararse caído para probar la degradación. */
public class StubPersonDirectory implements PersonDirectory {
    private final Map<Long, Person> people = new HashMap<>();
    public boolean available = true;

    public StubPersonDirectory with(long id, String status, String category) {
        people.put(id, new Person(id, status, category, "Nombre" + id, "Apellido" + id));
        return this;
    }

    @Override
    public Person person(long personId) {
        requireAvailable();
        Person person = people.get(personId);
        if (person == null) {
            throw new AcademicException(AcademicException.Kind.NOT_FOUND, "PERSON_NOT_FOUND",
                    "No se encontró la persona.");
        }
        return person;
    }

    @Override
    public Map<String, String> namesOf(List<String> personIds) {
        requireAvailable();
        Map<String, String> result = new HashMap<>();
        for (String id : personIds) {
            Person person = people.get(Long.parseLong(id));
            if (person != null) result.put(id, person.displayName());
        }
        return result;
    }

    private void requireAvailable() {
        if (!available) {
            throw new AcademicException(AcademicException.Kind.UNAVAILABLE, "PEOPLE_SERVICE_UNAVAILABLE",
                    "No fue posible validar la persona.");
        }
    }
}
