CREATE TABLE idempotency_request (
    operation VARCHAR(40) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    response_status SMALLINT NOT NULL,
    response_body JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (operation, idempotency_key),
    CONSTRAINT ck_idempotency_status CHECK (response_status BETWEEN 200 AND 299)
);

CREATE INDEX ix_idempotency_created_at ON idempotency_request(created_at);
