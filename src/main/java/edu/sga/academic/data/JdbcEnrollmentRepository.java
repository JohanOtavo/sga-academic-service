package edu.sga.academic.data;

import edu.sga.academic.domain.Enrollment;
import edu.sga.academic.domain.EnrollmentRepository;
import edu.sga.academic.domain.StudentEnrollment;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcEnrollmentRepository implements EnrollmentRepository {
    private final JdbcTemplate jdbc;

    public JdbcEnrollmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Enrollment> findById(long enrollmentId) {
        return single("SELECT * FROM enrollment WHERE id=?", enrollmentId);
    }

    @Override
    public Optional<Enrollment> findByIdForUpdate(long enrollmentId) {
        return single("SELECT * FROM enrollment WHERE id=? FOR UPDATE", enrollmentId);
    }

    @Override
    public List<Enrollment> byCourse(long courseId) {
        return jdbc.queryForList("SELECT * FROM enrollment WHERE course_id=? ORDER BY enrolled_at DESC,id DESC",
                courseId).stream().map(Rows::enrollment).toList();
    }

    @Override
    public List<Enrollment> activeByCourse(long courseId) {
        return jdbc.queryForList(
                "SELECT * FROM enrollment WHERE course_id=? AND status='ACTIVA' ORDER BY student_person_id",
                courseId).stream().map(Rows::enrollment).toList();
    }

    @Override
    public int countActiveOf(long courseId) {
        return count("SELECT count(*) FROM enrollment WHERE course_id=? AND status='ACTIVA'", courseId);
    }

    @Override
    public boolean hasActiveEnrollment(long courseId, long studentPersonId) {
        return count("""
                SELECT count(*) FROM enrollment
                WHERE course_id=? AND student_person_id=? AND status='ACTIVA'
                """, courseId, studentPersonId) > 0;
    }

    @Override
    public int countActiveInPeriod(long periodId, long studentPersonId) {
        return count("""
                SELECT count(*) FROM enrollment e JOIN academic_course c ON c.id=e.course_id
                WHERE c.period_id=? AND e.student_person_id=? AND e.status='ACTIVA'
                """, periodId, studentPersonId);
    }

    @Override
    public long create(long courseId, long studentPersonId) {
        Long id = jdbc.queryForObject(
                "INSERT INTO enrollment(course_id,student_person_id) VALUES(?,?) RETURNING id",
                Long.class, courseId, studentPersonId);
        if (id == null) throw new IllegalStateException("La inserción de la matrícula no devolvió identificador.");
        return id;
    }

    @Override
    public void cancel(long enrollmentId) {
        jdbc.update("UPDATE enrollment SET status='CANCELADA',cancelled_at=now() WHERE id=?", enrollmentId);
    }

    @Override
    public void lockStudent(long studentPersonId) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", studentPersonId);
    }

    @Override
    public List<StudentEnrollment> byStudent(long studentPersonId) {
        return jdbc.queryForList("""
                SELECT e.id enrollment_id,e.status enrollment_status,e.final_grade,e.approved,
                    c.id course_id,c.code,c.name,c.credits,
                    p.id period_id,p.code period_code,p.name period_name,p.status period_status
                FROM enrollment e JOIN academic_course c ON c.id=e.course_id
                    JOIN academic_period p ON p.id=c.period_id
                WHERE e.student_person_id=? ORDER BY p.start_date DESC,c.code
                """, studentPersonId).stream().map(Rows::studentEnrollment).toList();
    }

    @Override
    public int countIncompleteInPeriod(long periodId) {
        return count("""
                SELECT count(*) FROM enrollment e JOIN academic_course c ON c.id=e.course_id
                WHERE c.period_id=? AND e.status='ACTIVA'
                    AND (NOT EXISTS(SELECT 1 FROM grading_cut gc WHERE gc.course_id=c.id)
                        OR (SELECT count(*) FROM grading_cut gc WHERE gc.course_id=c.id)
                            <> (SELECT count(*) FROM academic_grade g JOIN grading_cut gc ON gc.id=g.cut_id
                                WHERE g.enrollment_id=e.id))
                """, periodId);
    }

    @Override
    public void finalizeGradesOfPeriod(long periodId) {
        jdbc.update("""
                UPDATE enrollment e SET final_grade=tot.grade,approved=tot.grade>=3.0,status='FINALIZADA'
                FROM (SELECT e2.id,round(sum(g.value*gc.weight)/100.0,1) grade
                      FROM enrollment e2 JOIN academic_course c ON c.id=e2.course_id
                          JOIN grading_cut gc ON gc.course_id=c.id
                          JOIN academic_grade g ON g.cut_id=gc.id AND g.enrollment_id=e2.id
                      WHERE c.period_id=? AND e2.status='ACTIVA' GROUP BY e2.id) tot
                WHERE e.id=tot.id
                """, periodId);
    }

    @Override
    public int countHistoryOf(long courseId) {
        return count("SELECT count(*) FROM enrollment WHERE course_id=?", courseId);
    }

    private Optional<Enrollment> single(String sql, Object... values) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, values);
        return rows.isEmpty() ? Optional.empty() : Optional.of(Rows.enrollment(rows.getFirst()));
    }

    private int count(String sql, Object... values) {
        Integer count = jdbc.queryForObject(sql, Integer.class, values);
        return count == null ? 0 : count;
    }
}
