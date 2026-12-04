-- =====================================================================
-- V2__security.sql
-- Security tables on top of V1 (schema payledger).
-- Keycloak remains the source of truth for identities, credentials and
-- sessions. These tables hold what the app/DB must enforce itself:
-- role -> permission mapping, login audit, token denylist, PIN lockout.
-- =====================================================================

SET search_path TO payledger, public;

-- ---------------------------------------------------------------------
-- 1. RBAC (changed only via migrations, never by the app at runtime)
-- ---------------------------------------------------------------------

CREATE TABLE security_role (
    code        TEXT PRIMARY KEY,
    realm       TEXT NOT NULL CHECK (realm IN ('STAFF','CUSTOMER')),
    description TEXT NOT NULL
);

CREATE TABLE permission (
    code        TEXT PRIMARY KEY,
    description TEXT NOT NULL
);

CREATE TABLE role_permission (
    role_code       TEXT NOT NULL REFERENCES security_role (code),
    permission_code TEXT NOT NULL REFERENCES permission (code),
    PRIMARY KEY (role_code, permission_code)
);

INSERT INTO security_role (code, realm, description) VALUES
 ('OPS_AGENT',       'STAFF',    'Front-line ops: KYC maker, raises adjustments'),
 ('OPS_SUPERVISOR',  'STAFF',    'KYC checker, approves adjustments, freezes accounts'),
 ('RISK_ANALYST',    'STAFF',    'Reviews fraud cases, edits fraud rules'),
 ('FINANCE_ANALYST', 'STAFF',    'Reconciliation and recon exceptions'),
 ('PLATFORM_ADMIN',  'STAFF',    'Staff and settings admin (no money approvals)'),
 ('AUDITOR',         'STAFF',    'Read-only across the platform'),
 ('CUSTOMER',        'CUSTOMER', 'Wallet holder'),
 ('MERCHANT',        'CUSTOMER', 'Merchant account owner');

INSERT INTO permission (code, description) VALUES
 ('USER_VIEW',           'View customer profiles'),
 ('KYC_VIEW',            'View KYC submissions and documents'),
 ('KYC_RECOMMEND',       'Maker: recommend approve/reject on a KYC'),
 ('KYC_DECIDE',          'Checker: final KYC decision'),
 ('ADJUSTMENT_CREATE',   'Maker: raise a manual adjustment'),
 ('ADJUSTMENT_APPROVE',  'Checker: approve/reject a manual adjustment'),
 ('LEDGER_VIEW',         'View journals, postings, trial balance'),
 ('FRAUD_CASE_VIEW',     'View fraud cases'),
 ('FRAUD_CASE_DECIDE',   'Release/reject a fraud case'),
 ('FRAUD_RULE_EDIT',     'Add fraud rule versions, toggle rules'),
 ('RECON_VIEW',          'View settlement files and recon runs'),
 ('RECON_RESOLVE',       'Resolve recon exceptions'),
 ('ACCOUNT_FREEZE',      'Freeze or unfreeze accounts'),
 ('AUDIT_VIEW',          'Read the audit log'),
 ('STAFF_MANAGE',        'Create or disable staff users'),
 ('SETTINGS_EDIT',       'Edit risk settings and tier limits');

-- Starter mapping: review with your team. Money-making and money-approving
-- are deliberately split across roles (separation of duties).
INSERT INTO role_permission (role_code, permission_code) VALUES
 ('OPS_AGENT','USER_VIEW'), ('OPS_AGENT','KYC_VIEW'), ('OPS_AGENT','KYC_RECOMMEND'),
 ('OPS_AGENT','ADJUSTMENT_CREATE'), ('OPS_AGENT','LEDGER_VIEW'),
 ('OPS_SUPERVISOR','USER_VIEW'), ('OPS_SUPERVISOR','KYC_VIEW'), ('OPS_SUPERVISOR','KYC_DECIDE'),
 ('OPS_SUPERVISOR','ADJUSTMENT_APPROVE'), ('OPS_SUPERVISOR','ACCOUNT_FREEZE'),
 ('OPS_SUPERVISOR','LEDGER_VIEW'), ('OPS_SUPERVISOR','FRAUD_CASE_VIEW'),
 ('RISK_ANALYST','USER_VIEW'), ('RISK_ANALYST','LEDGER_VIEW'), ('RISK_ANALYST','FRAUD_CASE_VIEW'),
 ('RISK_ANALYST','FRAUD_CASE_DECIDE'), ('RISK_ANALYST','FRAUD_RULE_EDIT'),
 ('FINANCE_ANALYST','LEDGER_VIEW'), ('FINANCE_ANALYST','RECON_VIEW'),
 ('FINANCE_ANALYST','RECON_RESOLVE'), ('FINANCE_ANALYST','ADJUSTMENT_CREATE'),
 ('PLATFORM_ADMIN','USER_VIEW'), ('PLATFORM_ADMIN','LEDGER_VIEW'),
 ('PLATFORM_ADMIN','STAFF_MANAGE'), ('PLATFORM_ADMIN','SETTINGS_EDIT'),
 ('AUDITOR','USER_VIEW'), ('AUDITOR','KYC_VIEW'), ('AUDITOR','LEDGER_VIEW'),
 ('AUDITOR','FRAUD_CASE_VIEW'), ('AUDITOR','RECON_VIEW'), ('AUDITOR','AUDIT_VIEW');

-- Tie staff_user.role to the role table (the V1 CHECK stays as a second guard)
ALTER TABLE staff_user
    ADD CONSTRAINT fk_staff_user_role FOREIGN KEY (role) REFERENCES security_role (code);

-- ---------------------------------------------------------------------
-- 2. Login attempts (append-only, for lockout rules and investigations)
-- ---------------------------------------------------------------------

CREATE TABLE login_attempt (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    realm          TEXT        NOT NULL CHECK (realm IN ('STAFF','CUSTOMER')),
    principal      TEXT        NOT NULL,          -- mobile (customer) or email (staff)
    success        BOOLEAN     NOT NULL,
    failure_reason TEXT,
    ip             INET,
    fingerprint    TEXT,
    at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_login_failure_reason CHECK (success OR failure_reason IS NOT NULL)
);
CREATE INDEX ix_login_principal ON login_attempt (realm, principal, at DESC);
CREATE INDEX ix_login_ip        ON login_attempt (ip, at DESC);
CREATE TRIGGER trg_login_attempt_no_change BEFORE UPDATE OR DELETE ON login_attempt
    FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_login_attempt_no_truncate BEFORE TRUNCATE ON login_attempt
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();

-- ---------------------------------------------------------------------
-- 3. JWT denylist (logout, frozen user, staff disabled)
-- ---------------------------------------------------------------------

CREATE TABLE revoked_token (
    jti        TEXT        PRIMARY KEY,
    subject    TEXT        NOT NULL,
    reason     TEXT        NOT NULL,
    revoked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL               -- token's own exp; purge after this
);
CREATE INDEX ix_revoked_expires ON revoked_token (expires_at);

-- ---------------------------------------------------------------------
-- 4. Transaction PIN lockout
-- ---------------------------------------------------------------------

CREATE TABLE pin_lock (
    user_id      BIGINT      PRIMARY KEY REFERENCES app_user (id),
    failed_count INTEGER     NOT NULL DEFAULT 0 CHECK (failed_count >= 0),
    locked_until TIMESTAMPTZ,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_pin_lock_touch BEFORE UPDATE ON pin_lock
    FOR EACH ROW EXECUTE FUNCTION touch_updated_at();

-- ---------------------------------------------------------------------
-- 5. Grants for the new tables
-- ---------------------------------------------------------------------

-- RBAC tables are read-only for the app: change them through migrations
GRANT SELECT ON security_role, permission, role_permission TO payledger_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON revoked_token, pin_lock TO payledger_app;
GRANT SELECT, INSERT ON login_attempt TO payledger_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA payledger TO payledger_app;
GRANT SELECT ON security_role, permission, role_permission,
                login_attempt, revoked_token, pin_lock TO payledger_readonly;

-- ---------------------------------------------------------------------
-- 6. Keycloak account linkage on app_user
-- ---------------------------------------------------------------------

ALTER TABLE app_user
    ALTER COLUMN mobile DROP NOT NULL,
    ADD COLUMN IF NOT EXISTS keycloak_user_id VARCHAR(64) UNIQUE,
    ADD COLUMN IF NOT EXISTS username         VARCHAR(64) UNIQUE,
    ADD COLUMN IF NOT EXISTS realm_name       VARCHAR(64) NOT NULL DEFAULT 'payledger-customer',
    ADD COLUMN IF NOT EXISTS role             VARCHAR(32) NOT NULL DEFAULT 'CUSTOMER',
    ADD COLUMN IF NOT EXISTS last_login_at    TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_app_user_realm_username
    ON app_user (realm_name, username);

ALTER TABLE payment_intent
    DROP CONSTRAINT IF EXISTS payment_intent_amount_check,
    ADD CONSTRAINT payment_intent_amount_check CHECK (amount >= 1000);
