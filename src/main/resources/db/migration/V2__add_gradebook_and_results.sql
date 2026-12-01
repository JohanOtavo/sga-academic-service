ALTER TABLE enrollment DROP CONSTRAINT ck_enrollment_status;
ALTER TABLE enrollment ADD CONSTRAINT ck_enrollment_status CHECK (status IN ('ACTIVA','CANCELADA','FINALIZADA'));
ALTER TABLE enrollment ADD COLUMN final_grade NUMERIC(2,1);
ALTER TABLE enrollment ADD COLUMN approved BOOLEAN;
ALTER TABLE enrollment ADD CONSTRAINT ck_enrollment_final_grade CHECK (final_grade IS NULL OR final_grade BETWEEN 0.0 AND 5.0);
ALTER TABLE enrollment ADD CONSTRAINT ck_enrollment_finalized CHECK (status <> 'FINALIZADA' OR (final_grade IS NOT NULL AND approved IS NOT NULL));

CREATE TABLE grading_cut (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    course_id BIGINT NOT NULL REFERENCES academic_course(id),
    number SMALLINT NOT NULL,
    weight NUMERIC(5,2) NOT NULL,
    description VARCHAR(60) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_grading_cut_number UNIQUE(course_id, number),
    CONSTRAINT ck_grading_cut_number CHECK(number BETWEEN 1 AND 10),
    CONSTRAINT ck_grading_cut_weight CHECK(weight > 0 AND weight <= 100)
);

CREATE TABLE academic_grade (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    enrollment_id BIGINT NOT NULL REFERENCES enrollment(id),
    cut_id BIGINT NOT NULL REFERENCES grading_cut(id),
    value NUMERIC(2,1) NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'REGISTRADA',
    recorded_by_person_id BIGINT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_at TIMESTAMPTZ,
    CONSTRAINT uq_academic_grade_enrollment_cut UNIQUE(enrollment_id,cut_id),
    CONSTRAINT ck_academic_grade_value CHECK(value BETWEEN 0.0 AND 5.0),
    CONSTRAINT ck_academic_grade_status CHECK(status IN ('REGISTRADA','CORREGIDA'))
);
CREATE INDEX ix_academic_grade_cut ON academic_grade(cut_id);

CREATE TABLE grade_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    grade_id BIGINT NOT NULL REFERENCES academic_grade(id),
    old_value NUMERIC(2,1),
    new_value NUMERIC(2,1) NOT NULL,
    operation VARCHAR(12) NOT NULL CHECK(operation IN ('REGISTRO','CORRECCION')),
    actor_person_id BIGINT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_grade_audit_grade_date ON grade_audit(grade_id, occurred_at DESC);
