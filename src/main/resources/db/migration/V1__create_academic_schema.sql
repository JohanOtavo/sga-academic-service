CREATE TABLE academic_period (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code VARCHAR(10) NOT NULL UNIQUE,
    name VARCHAR(60) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'PLANEADO',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_academic_period_dates CHECK (start_date <= end_date),
    CONSTRAINT ck_academic_period_status CHECK (status IN ('PLANEADO','ACTIVO','CERRADO'))
);
CREATE UNIQUE INDEX uq_academic_period_single_active ON academic_period(status) WHERE status = 'ACTIVO';

CREATE TABLE academic_course (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    period_id BIGINT NOT NULL REFERENCES academic_period(id),
    teacher_person_id BIGINT,
    code VARCHAR(15) NOT NULL,
    name VARCHAR(80) NOT NULL,
    credits SMALLINT NOT NULL,
    capacity INTEGER NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'CREADO',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_academic_course_period_code UNIQUE (period_id, code),
    CONSTRAINT ck_academic_course_credits CHECK (credits BETWEEN 1 AND 10),
    CONSTRAINT ck_academic_course_capacity CHECK (capacity >= 1),
    CONSTRAINT ck_academic_course_status CHECK (status IN ('CREADO','DISPONIBLE','INACTIVO'))
);
CREATE INDEX ix_academic_course_period ON academic_course(period_id, status);

CREATE TABLE enrollment (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    course_id BIGINT NOT NULL REFERENCES academic_course(id),
    student_person_id BIGINT NOT NULL,
    status VARCHAR(10) NOT NULL DEFAULT 'ACTIVA',
    enrolled_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    cancelled_at TIMESTAMPTZ,
    CONSTRAINT ck_enrollment_status CHECK (status IN ('ACTIVA','CANCELADA'))
);
CREATE UNIQUE INDEX uq_enrollment_active_course_student ON enrollment(course_id, student_person_id) WHERE status = 'ACTIVA';
CREATE INDEX ix_enrollment_course_status ON enrollment(course_id, status);
CREATE INDEX ix_enrollment_student_status ON enrollment(student_person_id, status);
