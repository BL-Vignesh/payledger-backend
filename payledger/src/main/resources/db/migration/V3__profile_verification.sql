-- Add contact verification flags on app_user and contact_otp_challenge table

SET search_path TO payledger, public;

ALTER TABLE app_user
    ADD COLUMN IF NOT EXISTS mobile_verified    BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS email_verified     BOOLEAN NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS mobile_verified_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS email_verified_at  TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS contact_otp_challenge (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES app_user (id),
    channel     TEXT        NOT NULL CHECK (channel IN ('MOBILE', 'EMAIL')),
    target      TEXT        NOT NULL,
    otp_hash    CHAR(64)    NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS ix_contact_otp_lookup
    ON contact_otp_challenge (user_id, channel, created_at DESC);
