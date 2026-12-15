-- Track independent mobile and email change counts on app_user (max 3 per channel)

SET search_path TO payledger, public;

ALTER TABLE app_user
    ADD COLUMN IF NOT EXISTS mobile_change_count INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS email_change_count  INT NOT NULL DEFAULT 0;
