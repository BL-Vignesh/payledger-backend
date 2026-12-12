-- Store email OTP validation challenges for wallet Change PIN and Forgot PIN workflows.

SET search_path TO payledger, public;

CREATE TABLE IF NOT EXISTS pin_otp_challenge (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT      NOT NULL REFERENCES app_user (id),
    purpose         TEXT        NOT NULL CHECK (purpose IN ('CHANGE_PIN', 'FORGOT_PIN')),
    email           TEXT        NOT NULL,
    otp_hash        CHAR(64)    NOT NULL,
    failed_attempts INTEGER     NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
    expires_at      TIMESTAMPTZ NOT NULL,
    verified_at     TIMESTAMPTZ,
    consumed_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS ix_pin_otp_challenge_lookup
    ON pin_otp_challenge (user_id, purpose, created_at DESC);

GRANT SELECT, INSERT, UPDATE, DELETE ON pin_otp_challenge TO payledger_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA payledger TO payledger_app;
GRANT SELECT ON pin_otp_challenge TO payledger_readonly;
