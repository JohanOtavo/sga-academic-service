package edu.sga.academic.data;

import edu.sga.academic.domain.AcademicException;
import edu.sga.academic.domain.AcademicException.Kind;
import edu.sga.academic.domain.Course;
import edu.sga.academic.domain.CourseDraft;
import edu.sga.academic.domain.CourseRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcCourseRepository implements CourseRepository {
    private static final String SELECT_COURSE = """
            SELECT c.*,p.code AS period_code,p.name AS period_name,p.status AS period_status,
                (SELECT count(*) FROM enrollment e WHERE e.course_id=c.id AND e.status='ACTIVA') AS enrolled
            FROM academic_course c JOIN academic_period p ON p.id=c.period_id
            """;

    private final JdbcTemplate jdbc;

    public JdbcCourseRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Course> findById(long courseId) {
        List<Map<String, Object>> rows = jdbc.queryForList(SELECT_COURSE + " WHERE c.id=?", courseId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(Rows.course(rows.getFirst()));
    }

    @Override
    public List<Course> listing(Long periodId, String status, String search) {
        StringBuilder sql = new StringBuilder(SELECT_COURSE).append(" WHERE TRUE");
        List<Object> values = new ArrayList<>();
        if (periodId != null) { sql.append(" AND c.period_id=?"); values.add(periodId); }
        if (status != null) { sql.append(" AND c.status=?"); values.add(status); }
        if (search != null && !search.isBlank()) {
            sql.append(" AND (c.code ILIKE ? OR c.name ILIKE ?)");
            String term = "%" + search.trim() + "%";
            values.add(term);
            values.add(term);
        }
        sql.append(" ORDER BY p.start_date DESC,c.code");
        return jdbc.queryForList(sql.toString(), values.toArray()).stream().map(Rows::course).toList();
    }

    @Override
    public List<Course> taughtBy(long teacherPersonId) {
        return jdbc.queryForList(SELECT_COURSE + " WHERE c.teacher_person_id=? ORDER BY p.start_date DESC,c.code",
                teacherPersonId).stream().map(Rows::course).toList();
    }

    @Override
    public long create(CourseDraft draft) {
        try {
            Long id = jdbc.queryForObject("""
                    INSERT INTO academic_course(period_id,teacher_person_id,code,name,credits,capacity)
                    VALUES(?,?,?,?,?,?) RETURNING id
                    """, Long.class, draft.periodId(), draft.teacherPersonId(), draft.code(), draft.name(),
                    draft.credits(), draft.capacity());
            if (id == null) throw new IllegalStateException("La inserción del curso no devolvió identificador.");
            return id;
        } catch (DuplicateKeyException duplicate) {
            throw codeTaken();
        }
    }

    @Override
    public boolean update(long courseId, CourseDraft draft) {
        try {
            return jdbc.update("""
                    UPDATE academic_course SET period_id=?,teacher_person_id=?,code=?,name=?,credits=?,capacity=?,
                        updated_at=now()
                    WHERE id=?
                    """, draft.periodId(), draft.teacherPersonId(), draft.code(), draft.name(), draft.credits(),
                    draft.capacity(), courseId) > 0;
        } catch (DuplicateKeyException duplicate) {
            throw codeTaken();
        }
    }

    @Override
    public void updateStatus(long courseId, String status) {
        jdbc.update("UPDATE academic_course SET status=?,updated_at=now() WHERE id=?", status, courseId);
    }

    @Override
    public void lockForEnrollment(long courseId) {
        jdbc.queryForList("SELECT id FROM academic_course WHERE id=? FOR UPDATE", courseId);
    }

    private static AcademicException codeTaken() {
        return new AcademicException(Kind.CONFLICT, "COURSE_CODE_EXISTS",
                "Ya existe un curso con ese código en el período.");
    }
}
