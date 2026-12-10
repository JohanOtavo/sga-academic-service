package edu.sga.academic.data;

import edu.sga.academic.domain.CutDraft;
import edu.sga.academic.domain.GradeEntry;
import edu.sga.academic.domain.GradingCut;
import edu.sga.academic.domain.GradingRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcGradingRepository implements GradingRepository {
    private final JdbcTemplate jdbc;

    public JdbcGradingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<GradingCut> cutsOf(long courseId) {
        return jdbc.queryForList(
                "SELECT id,number,weight,description FROM grading_cut WHERE course_id=? ORDER BY number", courseId)
                .stream().map(row -> new GradingCut(Rows.number(row.get("id")), (int) Rows.number(row.get("number")),
                        (BigDecimal) row.get("weight"), (String) row.get("description")))
                .toList();
    }

    @Override
    public int gradeCountOf(long courseId) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM academic_grade g JOIN grading_cut c ON c.id=g.cut_id WHERE c.course_id=?
                """, Integer.class, courseId);
        return count == null ? 0 : count;
    }

    @Override
    public void replaceCuts(long courseId, List<CutDraft> cuts) {
        jdbc.update("DELETE FROM grading_cut WHERE course_id=?", courseId);
        for (CutDraft cut : cuts) {
            jdbc.update("INSERT INTO grading_cut(course_id,number,weight,description) VALUES(?,?,?,?)",
                    courseId, cut.number(), cut.weight(), cut.description());
        }
    }

    @Override
    public Map<Long, List<GradeEntry>> gradesOf(List<Long> enrollmentIds) {
        Map<Long, List<GradeEntry>> result = new LinkedHashMap<>();
        for (Long enrollmentId : enrollmentIds) result.put(enrollmentId, new ArrayList<>());
        if (enrollmentIds.isEmpty()) return result;
        String placeholders = String.join(",", Collections.nCopies(enrollmentIds.size(), "?"));
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT e.id enrollment_id,c.id cut_id,c.number,c.weight,c.description,g.value,g.status
                FROM enrollment e JOIN grading_cut c ON c.course_id=e.course_id
                    LEFT JOIN academic_grade g ON g.cut_id=c.id AND g.enrollment_id=e.id
                WHERE e.id IN (""" + placeholders + ") ORDER BY e.id,c.number", enrollmentIds.toArray());
        for (Map<String, Object> row : rows) {
            BigDecimal value = (BigDecimal) row.get("value");
            result.computeIfAbsent(Rows.number(row.get("enrollment_id")), id -> new ArrayList<>())
                    .add(new GradeEntry(Rows.number(row.get("cut_id")), (int) Rows.number(row.get("number")),
                            (BigDecimal) row.get("weight"), (String) row.get("description"),
                            value == null ? null : value.setScale(1),
                            row.get("status") == null ? "PENDIENTE" : (String) row.get("status")));
        }
        return result;
    }

    @Override
    public boolean targetBelongsToCourse(long enrollmentId, long courseId, long cutId) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM enrollment e JOIN grading_cut c ON c.course_id=e.course_id
                WHERE e.id=? AND e.course_id=? AND e.status='ACTIVA' AND c.id=?
                """, Integer.class, enrollmentId, courseId, cutId);
        return count != null && count == 1;
    }

    @Override
    public Optional<StoredGrade> findForUpdate(long enrollmentId, long cutId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id,value FROM academic_grade WHERE enrollment_id=? AND cut_id=? FOR UPDATE",
                enrollmentId, cutId);
        return rows.isEmpty() ? Optional.empty()
                : Optional.of(new StoredGrade(Rows.number(rows.getFirst().get("id")),
                        (BigDecimal) rows.getFirst().get("value")));
    }

    @Override
    public void insertGrade(long enrollmentId, long cutId, BigDecimal value, long actorPersonId) {
        Long gradeId = jdbc.queryForObject("""
                INSERT INTO academic_grade(enrollment_id,cut_id,value,recorded_by_person_id)
                VALUES(?,?,?,?) RETURNING id
                """, Long.class, enrollmentId, cutId, value, actorPersonId);
        jdbc.update("INSERT INTO grade_audit(grade_id,new_value,operation,actor_person_id) VALUES(?,?,'REGISTRO',?)",
                gradeId, value, actorPersonId);
    }

    @Override
    public void correctGrade(long gradeId, BigDecimal previous, BigDecimal value, long actorPersonId) {
        jdbc.update("UPDATE academic_grade SET value=?,status='CORREGIDA',modified_at=now() WHERE id=?",
                value, gradeId);
        jdbc.update("""
                INSERT INTO grade_audit(grade_id,old_value,new_value,operation,actor_person_id)
                VALUES(?,?,?,'CORRECCION',?)
                """, gradeId, previous, value, actorPersonId);
    }


}
