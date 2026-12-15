-- =====================================================================
-- V1__payledger_baseline.sql
-- PayLedger: single-schema baseline (PostgreSQL 16)
-- Consolidates the old V1-V8 (common, identity, ledger, payment, risk,
-- recon, notify, reference data, roles/grants) into schema "payledger",
-- plus extra supporting tables (section 9).
--
-- Rules: money = BIGINT paise, never float. Timestamps = TIMESTAMPTZ (UTC).
-- Custom SQLSTATEs: PL001 unbalanced journal, PL002 immutable/blocked change,
-- PL003 insufficient funds / closed account, PL004 insufficient available
-- balance for hold, PL005 refund rule violation.
-- Later changes go in V2, V3 ... never edit this file after it has run.
-- =====================================================================

CREATE SCHEMA IF NOT EXISTS payledger;
SET search_path TO payledger, public;

-- ---------------------------------------------------------------------
-- 1. COMMON: helpers, idempotency, outbox, audit
-- ---------------------------------------------------------------------

CREATE OR REPLACE FUNCTION touch_updated_at() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END $$;

CREATE OR REPLACE FUNCTION forbid_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Table %.% is protected (% blocked)',
        TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'PL002';
END $$;

CREATE TABLE idempotency_record (
    scope          TEXT        NOT NULL,
    idem_key       UUID        NOT NULL,
    endpoint       TEXT        NOT NULL,
    request_hash   CHAR(64)    NOT NULL,
    status         TEXT        NOT NULL DEFAULT 'IN_PROGRESS'
                   CHECK (status IN ('IN_PROGRESS','COMPLETED')),
    response_code  INTEGER,
    response_body  JSONB,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at     TIMESTAMPTZ NOT NULL DEFAULT now() + INTERVAL '24 hours',
    PRIMARY KEY (scope, idem_key)
);
CREATE INDEX ix_idempotency_expires ON idempotency_record (expires_at);

CREATE TABLE outbox_event (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    aggregate_type TEXT        NOT NULL,
    aggregate_id   TEXT        NOT NULL,
    event_type     TEXT        NOT NULL,
    payload        JSONB       NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at   TIMESTAMPTZ
);
CREATE INDEX ix_outbox_unpublished ON outbox_event (id) WHERE published_at IS NULL;

CREATE TABLE processed_event (
    consumer     TEXT        NOT NULL,
    event_id     BIGINT      NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (consumer, event_id)
);

CREATE TABLE audit_log (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_type  TEXT        NOT NULL
                CHECK (actor_type IN ('CUSTOMER','STAFF','SYSTEM','MERCHANT')),
    actor_id    TEXT,
    action      TEXT        NOT NULL,
    target_type TEXT,
    target_id   TEXT,
    details     JSONB,
    ip          INET,
    at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_audit_actor  ON audit_log (actor_type, actor_id, at DESC);
CREATE INDEX ix_audit_target ON audit_log (target_type, target_id, at DESC);
CREATE TRIGGER trg_audit_log_no_change
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_audit_log_no_truncate
    BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();

-- ---------------------------------------------------------------------
-- 2. IDENTITY & KYC
-- ---------------------------------------------------------------------

CREATE TABLE tier (
    code               TEXT PRIMARY KEY CHECK (code IN ('BASIC','FULL')),
    name               TEXT        NOT NULL,
    balance_cap        BIGINT      NOT NULL CHECK (balance_cap > 0),
    monthly_load_limit BIGINT      NOT NULL CHECK (monthly_load_limit >= 0),
    p2p_daily_limit    BIGINT      NOT NULL CHECK (p2p_daily_limit >= 0),
    txn_count_daily    INTEGER     NOT NULL CHECK (txn_count_daily > 0),
    p2p_allowed        BOOLEAN     NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    version            BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_tier_p2p CHECK (p2p_allowed OR p2p_daily_limit = 0)
);
CREATE TRIGGER trg_tier_touch BEFORE UPDATE ON tier
    FOR EACH ROW EXECUTE FUNCTION touch_updated_at();

CREATE TABLE app_user (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    mobile     VARCHAR(10) NOT NULL UNIQUE CHECK (mobile ~ '^[6-9][0-9]{9}$'),
    name       TEXT        NOT NULL,
    email      TEXT,
    tier_code  TEXT        NOT NULL DEFAULT 'BASIC' REFERENCES tier (code),
    kyc_status TEXT        NOT NULL DEFAULT 'NOT_STARTED'
               CHECK (kyc_status IN ('NOT_STARTED','SUBMITTED','RECOMMENDED','APPROVED','REJECTED')),
    status     TEXT        NOT NULL DEFAULT 'ACTIVE'
               CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
    pin_hash   TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version    BIGINT      NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_app_user_email ON app_user (lower(email)) WHERE email IS NOT NULL;
CREATE TRIGGER trg_app_user_touch BEFORE UPDATE ON app_user
    FOR EACH ROW EXECUTE FUNCTION touch_updated_at();

CREATE TABLE device (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id       BIGINT      NOT NULL REFERENCES app_user (id),
    fingerprint   TEXT        NOT NULL,
    platform      TEXT        NOT NULL,
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_ip       INET,
    trusted       BOOLEAN     NOT NULL DEFAULT false,
    revoked_at    TIMESTAMPTZ,
    UNIQUE (user_id, fingerprint)
);

CREATE TABLE staff_user (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    keycloak_id UUID        NOT NULL UNIQUE,
    name        TEXT        NOT NULL,
    email       TEXT        NOT NULL UNIQUE,
    role        TEXT        NOT NULL
                CHECK (role IN ('OPS_AGENT','OPS_SUPERVISOR','RISK_ANALYST',
                                'FINANCE_ANALYST','PLATFORM_ADMIN','AUDITOR')),
    mfa_enabled BOOLEAN     NOT NULL DEFAULT false,
    status      TEXT        NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DISABLED')),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE kyc_submission (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id              BIGINT      NOT NULL REFERENCES app_user (id),
    status               TEXT        NOT NULL DEFAULT 'SUBMITTED'
                         CHECK (status IN ('SUBMITTED','RECOMMENDED','APPROVED','REJECTED')),
    submitted_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    maker_id             BIGINT      REFERENCES staff_user (id),
    maker_recommendation TEXT        CHECK (maker_recommendation IN ('APPROVE','REJECT')),
    maker_note           TEXT,
    recommended_at       TIMESTAMPTZ,
    checker_id           BIGINT      REFERENCES staff_user (id),
    decision_reason      TEXT,
    decided_at           TIMESTAMPTZ,
    version              BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_kyc_maker_checker CHECK (checker_id <> maker_id),
    CONSTRAINT ck_kyc_state CHECK (
        (status = 'SUBMITTED'   AND maker_id IS NULL AND checker_id IS NULL AND decided_at IS NULL)
     OR (status = 'RECOMMENDED' AND maker_id IS NOT NULL AND maker_recommendation IS NOT NULL
                                AND recommended_at IS NOT NULL AND checker_id IS NULL AND decided_at IS NULL)
     OR (status IN ('APPROVED','REJECTED') AND maker_id IS NOT NULL
                                AND checker_id IS NOT NULL AND decided_at IS NOT NULL))
);
CREATE UNIQUE INDEX ux_kyc_one_open_per_user ON kyc_submission (user_id)
    WHERE status IN ('SUBMITTED','RECOMMENDED');
CREATE INDEX ix_kyc_queue ON kyc_submission (status, submitted_at)
    WHERE status IN ('SUBMITTED','RECOMMENDED');

CREATE TABLE kyc_document (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    submission_id   BIGINT      NOT NULL REFERENCES kyc_submission (id),
    doc_type        TEXT        NOT NULL
                    CHECK (doc_type IN ('AADHAAR','PAN','PASSPORT','DRIVING_LICENCE','VOTER_ID','SELFIE')),
    masked_number   TEXT,
    storage_key     TEXT        NOT NULL,
    checksum_sha256 CHAR(64)    NOT NULL,
    size_bytes      BIGINT      NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 5242880),
    uploaded_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (submission_id, doc_type)
);

CREATE TABLE merchant (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_user_id BIGINT      NOT NULL REFERENCES app_user (id),
    name          TEXT        NOT NULL,
    category      TEXT        NOT NULL,
    mdr_bps       INTEGER     NOT NULL DEFAULT 0 CHECK (mdr_bps BETWEEN 0 AND 1000),
    status        TEXT        NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    version       BIGINT      NOT NULL DEFAULT 0
);
CREATE TRIGGER trg_merchant_touch BEFORE UPDATE ON merchant
    FOR EACH ROW EXECUTE FUNCTION touch_updated_at();

CREATE TABLE merchant_qr (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    merchant_id  BIGINT      NOT NULL REFERENCES merchant (id),
    qr_payload   TEXT        NOT NULL UNIQUE,
    fixed_amount BIGINT      CHECK (fixed_amount IS NULL OR fixed_amount > 0),
    active       BOOLEAN     NOT NULL DEFAULT true,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- 3. LEDGER
-- ---------------------------------------------------------------------

CREATE TABLE account (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_no     TEXT        NOT NULL UNIQUE,
    owner_type     TEXT        NOT NULL CHECK (owner_type IN ('USER','MERCHANT','PLATFORM')),
    owner_id       BIGINT,
    type           TEXT        NOT NULL
                   CHECK (type IN ('USER_WALLET','MERCHANT','GATEWAY_CLEARING','BANK',
                                   'FEE_INCOME','GATEWAY_FEES','SUSPENSE','ADJUSTMENT')),
    name           TEXT        NOT NULL,
    currency       CHAR(3)     NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    normal_side    TEXT        NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
    allow_negative BOOLEAN     NOT NULL DEFAULT false,
    status         TEXT        NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','FROZEN','CLOSED')),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    version        BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_account_owner CHECK (
        (owner_type = 'PLATFORM' AND owner_id IS NULL)
     OR (owner_type <> 'PLATFORM' AND owner_id IS NOT NULL)),
    CONSTRAINT ck_account_type CHECK (
        (owner_type = 'USER'     AND type = 'USER_WALLET')
     OR (owner_type = 'MERCHANT' AND type = 'MERCHANT')
     OR (owner_type = 'PLATFORM' AND type NOT IN ('USER_WALLET','MERCHANT')))
);
CREATE UNIQUE INDEX ux_account_owner_type ON account (owner_type, owner_id, type);

CREATE TABLE balance_snapshot (
    account_id      BIGINT      PRIMARY KEY REFERENCES account (id),
    balance         BIGINT      NOT NULL DEFAULT 0,
    last_posting_id BIGINT,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE OR REPLACE FUNCTION create_snapshot() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO balance_snapshot (account_id, balance) VALUES (NEW.id, 0);
    RETURN NEW;
END $$;
CREATE TRIGGER trg_account_snapshot AFTER INSERT ON account
    FOR EACH ROW EXECUTE FUNCTION create_snapshot();

CREATE TABLE journal_entry (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journal_no     BIGINT GENERATED ALWAYS AS IDENTITY (START WITH 200001) NOT NULL UNIQUE,
    type           TEXT        NOT NULL
                   CHECK (type IN ('TOPUP','P2P_TRANSFER','MERCHANT_PAYMENT','MERCHANT_REFUND',
                                   'GATEWAY_SETTLEMENT','ADJUSTMENT','REVERSAL')),
    reference_type TEXT        NOT NULL,
    reference_id   TEXT        NOT NULL,
    actor_type     TEXT,
    actor_id       TEXT,
    reverses_id    BIGINT      UNIQUE REFERENCES journal_entry (id),
    memo           TEXT,
    posted_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_journal_reversal CHECK ((type = 'REVERSAL') = (reverses_id IS NOT NULL)),
    CONSTRAINT ux_journal_reference UNIQUE (reference_type, reference_id, type)
);
CREATE INDEX ix_journal_posted ON journal_entry (posted_at);

CREATE TABLE posting (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    journal_id BIGINT      NOT NULL REFERENCES journal_entry (id),
    account_id BIGINT      NOT NULL REFERENCES account (id),
    direction  TEXT        NOT NULL CHECK (direction IN ('DEBIT','CREDIT')),
    amount     BIGINT      NOT NULL CHECK (amount > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_posting_account ON posting (account_id, id);
CREATE INDEX ix_posting_journal ON posting (journal_id);

-- Immutability (ML-02): no UPDATE / DELETE / TRUNCATE
CREATE TRIGGER trg_posting_no_change BEFORE UPDATE OR DELETE ON posting
    FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_posting_no_truncate BEFORE TRUNCATE ON posting
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_journal_no_change BEFORE UPDATE OR DELETE ON journal_entry
    FOR EACH ROW EXECUTE FUNCTION forbid_change();
CREATE TRIGGER trg_journal_no_truncate BEFORE TRUNCATE ON journal_entry
    FOR EACH STATEMENT EXECUTE FUNCTION forbid_change();

-- Snapshot upkeep + non-negative balances (ML-03). The UPDATE row-locks the
-- snapshot, so concurrent postings on one account serialise.
CREATE OR REPLACE FUNCTION apply_posting() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    a      account%ROWTYPE;
    delta  BIGINT;
    newbal BIGINT;
BEGIN
    SELECT * INTO a FROM account WHERE id = NEW.account_id;
    delta := CASE WHEN NEW.direction = a.normal_side THEN NEW.amount ELSE -NEW.amount END;

    IF a.status = 'CLOSED' THEN
        RAISE EXCEPTION 'Account % is closed', a.account_no USING ERRCODE = 'PL003';
    END IF;
    IF a.status = 'FROZEN' AND delta < 0 THEN
        RAISE EXCEPTION 'Account % is frozen (outflow blocked)', a.account_no USING ERRCODE = 'PL003';
    END IF;

    UPDATE balance_snapshot
       SET balance = balance + delta, last_posting_id = NEW.id, updated_at = now()
     WHERE account_id = NEW.account_id
    RETURNING balance INTO newbal;

    IF newbal < 0 AND NOT a.allow_negative THEN
        RAISE EXCEPTION 'Insufficient funds on account %', a.account_no USING ERRCODE = 'PL003';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_posting_apply AFTER INSERT ON posting
    FOR EACH ROW EXECUTE FUNCTION apply_posting();

-- Balanced journals (ML-01): >= 2 postings and debits = credits, checked at COMMIT
CREATE OR REPLACE FUNCTION check_journal_balanced() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    jid  BIGINT;
    cnt  INTEGER;
    diff NUMERIC;
BEGIN
    IF TG_TABLE_NAME = 'posting' THEN
        jid := NEW.journal_id;
    ELSE
        jid := NEW.id;
    END IF;
    SELECT count(*), COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE -amount END), 0)
      INTO cnt, diff
      FROM posting WHERE journal_id = jid;
    IF cnt < 2 OR diff <> 0 THEN
        RAISE EXCEPTION 'Journal % unbalanced (postings=%, debits-credits=%)', jid, cnt, diff
            USING ERRCODE = 'PL001';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER trg_posting_balanced AFTER INSERT ON posting
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_journal_balanced();
CREATE CONSTRAINT TRIGGER trg_journal_has_postings AFTER INSERT ON journal_entry
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION check_journal_balanced();

CREATE TABLE hold (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id  BIGINT      NOT NULL REFERENCES account (id),
    amount      BIGINT      NOT NULL CHECK (amount > 0),
    reason_type TEXT        NOT NULL CHECK (reason_type IN ('TRANSFER','MERCHANT_PAYMENT')),
    reason_id   BIGINT      NOT NULL,
    status      TEXT        NOT NULL DEFAULT 'ACTIVE'
                CHECK (status IN ('ACTIVE','CAPTURED','RELEASED','EXPIRED')),
    expires_at  TIMESTAMPTZ NOT NULL DEFAULT now() + INTERVAL '15 minutes',
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at   TIMESTAMPTZ,
    version     BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_hold_closed CHECK ((status = 'ACTIVE') = (closed_at IS NULL)),
    CONSTRAINT ux_hold_reason UNIQUE (reason_type, reason_id)
);
CREATE INDEX ix_hold_active  ON hold (account_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_hold_expiry  ON hold (expires_at) WHERE status = 'ACTIVE';

CREATE OR REPLACE FUNCTION check_hold_available() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    bal  BIGINT;
    held NUMERIC;
BEGIN
    SELECT balance INTO bal FROM balance_snapshot
     WHERE account_id = NEW.account_id FOR UPDATE;
    SELECT COALESCE(SUM(amount), 0) INTO held FROM hold
     WHERE account_id = NEW.account_id AND status = 'ACTIVE' AND expires_at > now();
    IF bal - held < NEW.amount THEN
        RAISE EXCEPTION 'Insufficient available balance (balance=%, held=%, need=%)',
            bal, held, NEW.amount USING ERRCODE = 'PL004';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_hold_available BEFORE INSERT ON hold
    FOR EACH ROW WHEN (NEW.status = 'ACTIVE') EXECUTE FUNCTION check_hold_available();

CREATE TABLE adjustment (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id         BIGINT      NOT NULL REFERENCES account (id),
    direction          TEXT        NOT NULL CHECK (direction IN ('DEBIT','CREDIT')),
    amount             BIGINT      NOT NULL CHECK (amount > 0),
    reason             TEXT        NOT NULL CHECK (length(btrim(reason)) >= 10),
    recon_exception_id BIGINT,
    maker_id           BIGINT      NOT NULL REFERENCES staff_user (id),
    checker_id         BIGINT      REFERENCES staff_user (id),
    status             TEXT        NOT NULL DEFAULT 'PENDING'
                       CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    journal_id         BIGINT      REFERENCES journal_entry (id),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at         TIMESTAMPTZ,
    version            BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_adjustment_two_person CHECK (checker_id <> maker_id),
    CONSTRAINT ck_adjustment_state CHECK (
        (status = 'PENDING'  AND checker_id IS NULL AND journal_id IS NULL AND decided_at IS NULL)
     OR (status = 'APPROVED' AND checker_id IS NOT NULL AND journal_id IS NOT NULL AND decided_at IS NOT NULL)
     OR (status = 'REJECTED' AND checker_id IS NOT NULL AND journal_id IS NULL AND decided_at IS NOT NULL))
);
CREATE INDEX ix_adjustment_pending ON adjustment (created_at) WHERE status = 'PENDING';

-- Ledger views (ML-04..06)
CREATE VIEW v_trial_balance AS
SELECT a.id AS account_id, a.account_no, a.name, a.type,
       COALESCE(SUM(p.amount) FILTER (WHERE p.direction = 'DEBIT'),  0) AS total_debits,
       COALESCE(SUM(p.amount) FILTER (WHERE p.direction = 'CREDIT'), 0) AS total_credits
  FROM account a LEFT JOIN posting p ON p.account_id = a.id
 GROUP BY a.id, a.account_no, a.name, a.type;

CREATE VIEW v_global_imbalance AS
SELECT COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE -amount END), 0) AS imbalance
  FROM posting;

CREATE VIEW v_snapshot_drift AS
SELECT a.id AS account_id, a.account_no,
       s.balance AS snapshot_balance, c.computed AS computed_balance,
       s.balance - c.computed AS drift
  FROM account a
  JOIN balance_snapshot s ON s.account_id = a.id
  CROSS JOIN LATERAL (
        SELECT COALESCE(SUM(CASE WHEN p.direction = a.normal_side THEN p.amount ELSE -p.amount END), 0) AS computed
          FROM posting p WHERE p.account_id = a.id) c
 WHERE s.balance <> c.computed;

CREATE VIEW v_available_balance AS
SELECT s.account_id, s.balance,
       COALESCE(h.held, 0) AS held,
       s.balance - COALESCE(h.held, 0) AS available
  FROM balance_snapshot s
  LEFT JOIN (SELECT account_id, SUM(amount) AS held FROM hold
              WHERE status = 'ACTIVE' AND expires_at > now()
              GROUP BY account_id) h ON h.account_id = s.account_id;

-- ---------------------------------------------------------------------
-- 4. PAYMENT: top-up intents, webhooks, transfers (saga), refunds
-- ---------------------------------------------------------------------

CREATE TABLE payment_intent (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id            BIGINT      NOT NULL REFERENCES app_user (id),
    wallet_account_id  BIGINT      NOT NULL REFERENCES account (id),
    amount             BIGINT      NOT NULL CHECK (amount >= 10000),
    currency           CHAR(3)     NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    gateway            TEXT        NOT NULL CHECK (gateway IN ('RAZORPAY','STRIPE')),
    gateway_order_id   TEXT        UNIQUE,
    gateway_payment_id TEXT        UNIQUE,
    status             TEXT        NOT NULL DEFAULT 'CREATED'
                       CHECK (status IN ('CREATED','AUTHORIZED','CAPTURED','FAILED','EXPIRED')),
    failure_reason     TEXT,
    idempotency_key    UUID        NOT NULL UNIQUE,
    journal_id         BIGINT      REFERENCES journal_entry (id),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    version            BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_pi_captured CHECK (status <> 'CAPTURED' OR (journal_id IS NOT NULL AND gateway_payment_id IS NOT NULL))
);
CREATE INDEX ix_pi_user    ON payment_intent (user_id, created_at DESC);
CREATE INDEX ix_pi_pending ON payment_intent (created_at) WHERE status IN ('CREATED','AUTHORIZED');
CREATE TRIGGER trg_pi_touch BEFORE UPDATE ON payment_intent
    FOR EACH ROW EXECUTE FUNCTION touch_updated_at();

CREATE TABLE gateway_webhook_log (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    gateway           TEXT        NOT NULL,
    gateway_event_id  TEXT,
    event_type        TEXT,
    payment_intent_id BIGINT      REFERENCES payment_intent (id),
    payload           JSONB,
    raw_body          TEXT        NOT NULL,   -- exact bytes, needed to re-verify signatures
    signature_ok      BOOLEAN     NOT NULL,
    received_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at      TIMESTAMPTZ,
    process_result    TEXT,
    CONSTRAINT ux_webhook_event UNIQUE (gateway, gateway_event_id)
);

CREATE TABLE transfer (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transfer_no     BIGINT GENERATED ALWAYS AS IDENTITY (START WITH 90000001) NOT NULL UNIQUE,
    type            TEXT        NOT NULL CHECK (type IN ('P2P','MERCHANT')),
    from_account_id BIGINT      NOT NULL REFERENCES account (id),
    to_account_id   BIGINT      NOT NULL REFERENCES account (id),
    amount          BIGINT      NOT NULL CHECK (amount > 0),
    fee             BIGINT      NOT NULL DEFAULT 0 CHECK (fee >= 0),
    note            TEXT,
    status          TEXT        NOT NULL DEFAULT 'INITIATED'
                    CHECK (status IN ('INITIATED','HELD','UNDER_REVIEW','COMPLETED','FAILED','REVERSED')),
    saga_step       TEXT        NOT NULL DEFAULT 'VALIDATE'
                    CHECK (saga_step IN ('VALIDATE','HOLD','SCORE','POST','CAPTURE','DONE','COMPENSATED')),
    fail_reason     TEXT,
    fraud_score     INTEGER     CHECK (fraud_score IS NULL OR fraud_score >= 0),
    idempotency_key UUID        NOT NULL UNIQUE,
    hold_id         BIGINT      REFERENCES hold (id),
    journal_id      BIGINT      REFERENCES journal_entry (id),
    initiated_by    BIGINT      NOT NULL REFERENCES app_user (id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    version         BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_transfer_distinct CHECK (from_account_id <> to_account_id),
    CONSTRAINT ck_transfer_fee      CHECK (fee <= amount),
    CONSTRAINT ck_transfer_done     CHECK (status <> 'COMPLETED' OR (journal_id IS NOT NULL AND saga_step = 'DONE')),
    CONSTRAINT ck_transfer_failed   CHECK (status <> 'FAILED' OR fail_reason IS NOT NULL)
);
CREATE INDEX ix_transfer_from     ON transfer (from_account_id, created_at DESC);
CREATE INDEX ix_transfer_to       ON transfer (to_account_id, created_at DESC);
CREATE INDEX ix_transfer_inflight ON transfer (updated_at)
    WHERE status IN ('INITIATED','HELD','UNDER_REVIEW');
CREATE TRIGGER trg_transfer_touch BEFORE UPDATE ON transfer
    FOR EACH ROW EXECUTE FUNCTION touch_updated_at();

CREATE TABLE saga_step_log (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transfer_id BIGINT      NOT NULL REFERENCES transfer (id),
    step        TEXT        NOT NULL,
    outcome     TEXT        NOT NULL CHECK (outcome IN ('OK','FAILED','HELD','COMPENSATED')),
    detail      TEXT,
    at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_saga_log_transfer ON saga_step_log (transfer_id, id);

CREATE TABLE refund (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transfer_id     BIGINT      NOT NULL REFERENCES transfer (id),
    amount          BIGINT      NOT NULL CHECK (amount > 0),
    reason          TEXT,
    status          TEXT        NOT NULL DEFAULT 'PENDING'
                    CHECK (status IN ('PENDING','COMPLETED','FAILED')),
    idempotency_key UUID        NOT NULL UNIQUE,
    journal_id      BIGINT      REFERENCES journal_entry (id),
    requested_by    BIGINT      NOT NULL REFERENCES app_user (id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_refund_transfer ON refund (transfer_id);

CREATE OR REPLACE FUNCTION check_refund() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    t       transfer%ROWTYPE;
    already NUMERIC;
BEGIN
    SELECT * INTO t FROM transfer WHERE id = NEW.transfer_id FOR UPDATE;
    IF NOT FOUND OR t.type <> 'MERCHANT' OR t.status <> 'COMPLETED' THEN
        RAISE EXCEPTION 'Only completed merchant payments can be refunded' USING ERRCODE = 'PL005';
    END IF;
    IF now() > t.created_at + INTERVAL '30 days' THEN
        RAISE EXCEPTION 'Refund window (30 days) has passed' USING ERRCODE = 'PL005';
    END IF;
    SELECT COALESCE(SUM(amount), 0) INTO already FROM refund
     WHERE transfer_id = NEW.transfer_id AND status IN ('PENDING','COMPLETED');
    IF already + NEW.amount > t.amount THEN
        RAISE EXCEPTION 'Refunds (% + %) exceed original amount %', already, NEW.amount, t.amount
            USING ERRCODE = 'PL005';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_refund_check BEFORE INSERT ON refund
    FOR EACH ROW EXECUTE FUNCTION check_refund();

-- ---------------------------------------------------------------------
-- 5. RISK
-- ---------------------------------------------------------------------

CREATE TABLE fraud_rule (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code        TEXT        NOT NULL,
    version     INTEGER     NOT NULL DEFAULT 1 CHECK (version > 0),
    description TEXT        NOT NULL,
    weight      INTEGER     NOT NULL CHECK (weight BETWEEN 0 AND 100),
    params      JSONB       NOT NULL DEFAULT '{}'::jsonb,
    enabled     BOOLEAN     NOT NULL DEFAULT true,
    created_by  BIGINT      REFERENCES staff_user (id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (code, version)
);

-- Only "enabled" may change; new behaviour = new version row
CREATE OR REPLACE FUNCTION guard_rule_update() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.id, NEW.code, NEW.version, NEW.description, NEW.weight, NEW.params, NEW.created_by, NEW.created_at)
       IS DISTINCT FROM
       (OLD.id, OLD.code, OLD.version, OLD.description, OLD.weight, OLD.params, OLD.created_by, OLD.created_at) THEN
        RAISE EXCEPTION 'fraud_rule rows are immutable except "enabled"; insert a new version'
            USING ERRCODE = 'PL002';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_fraud_rule_guard BEFORE UPDATE ON fraud_rule
    FOR EACH ROW EXECUTE FUNCTION guard_rule_update();
CREATE TRIGGER trg_fraud_rule_no_delete BEFORE DELETE ON fraud_rule
    FOR EACH ROW EXECUTE FUNCTION forbid_change();

CREATE VIEW v_active_rule AS
SELECT DISTINCT ON (code) *
  FROM fraud_rule
 ORDER BY code, version DESC;

CREATE TABLE risk_setting (
    key        TEXT        PRIMARY KEY,
    value      BIGINT      NOT NULL,
    updated_by BIGINT      REFERENCES staff_user (id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE fraud_case (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    transfer_id BIGINT      NOT NULL UNIQUE REFERENCES transfer (id),
    score       INTEGER     NOT NULL CHECK (score >= 0),
    status      TEXT        NOT NULL DEFAULT 'OPEN'
                CHECK (status IN ('OPEN','RELEASED','REJECTED','ESCALATED')),
    assignee_id BIGINT      REFERENCES staff_user (id),
    decided_by  BIGINT      REFERENCES staff_user (id),
    decided_at  TIMESTAMPTZ,
    note        TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    version     BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT ck_fraud_case_decision CHECK (
        status NOT IN ('RELEASED','REJECTED') OR (decided_by IS NOT NULL AND decided_at IS NOT NULL))
);
CREATE INDEX ix_fraud_case_queue ON fraud_case (created_at) WHERE status IN ('OPEN','ESCALATED');

CREATE TABLE fraud_rule_hit (
    case_id BIGINT  NOT NULL REFERENCES fraud_case (id),
    rule_id BIGINT  NOT NULL REFERENCES fraud_rule (id),
    score   INTEGER NOT NULL CHECK (score >= 0),
    PRIMARY KEY (case_id, rule_id)
);

-- ---------------------------------------------------------------------
-- 6. RECON & NOTIFY
-- ---------------------------------------------------------------------

CREATE TABLE settlement_file (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    gateway     TEXT        NOT NULL,
    file_date   DATE        NOT NULL,
    file_name   TEXT        NOT NULL,
    checksum    CHAR(64)    NOT NULL UNIQUE,
    line_count  INTEGER     NOT NULL CHECK (line_count >= 0),
    status      TEXT        NOT NULL DEFAULT 'IMPORTED'
                CHECK (status IN ('IMPORTED','MATCHING','COMPLETED','FAILED')),
    imported_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (gateway, file_date, file_name)
);

CREATE TABLE settlement_record (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    file_id            BIGINT      NOT NULL REFERENCES settlement_file (id),
    line_no            INTEGER     NOT NULL,
    gateway_payment_id TEXT        NOT NULL,
    amount             BIGINT      NOT NULL CHECK (amount > 0),
    fee                BIGINT      NOT NULL DEFAULT 0 CHECK (fee >= 0),
    tax                BIGINT      NOT NULL DEFAULT 0 CHECK (tax >= 0),
    settled_at         TIMESTAMPTZ,
    match_status       TEXT        NOT NULL DEFAULT 'PENDING'
                       CHECK (match_status IN ('PENDING','MATCHED','AMOUNT_MISMATCH',
                                               'MISSING_IN_LEDGER','DUPLICATE')),
    payment_intent_id  BIGINT      REFERENCES payment_intent (id),
    UNIQUE (file_id, line_no)
);
CREATE INDEX ix_settlement_payment ON settlement_record (gateway_payment_id);

CREATE TABLE recon_run (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    file_id         BIGINT      NOT NULL REFERENCES settlement_file (id),
    started_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at     TIMESTAMPTZ,
    matched_count   INTEGER     NOT NULL DEFAULT 0,
    exception_count INTEGER     NOT NULL DEFAULT 0,
    status          TEXT        NOT NULL DEFAULT 'RUNNING'
                    CHECK (status IN ('RUNNING','COMPLETED','FAILED'))
);

CREATE TABLE recon_exception (
    id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run_id               BIGINT      NOT NULL REFERENCES recon_run (id),
    settlement_record_id BIGINT      REFERENCES settlement_record (id),
    payment_intent_id    BIGINT      REFERENCES payment_intent (id),
    type                 TEXT        NOT NULL
                         CHECK (type IN ('AMOUNT_MISMATCH','MISSING_IN_LEDGER','MISSING_IN_GATEWAY','DUPLICATE')),
    amount               BIGINT,
    detail               TEXT,
    status               TEXT        NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED')),
    resolved_by          BIGINT      REFERENCES staff_user (id),
    resolution_note      TEXT,
    adjustment_id        BIGINT      REFERENCES adjustment (id),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at          TIMESTAMPTZ,
    CONSTRAINT ck_recon_exc_ref CHECK (settlement_record_id IS NOT NULL OR payment_intent_id IS NOT NULL),
    CONSTRAINT ck_recon_exc_resolved CHECK (
        status = 'OPEN' OR (resolved_by IS NOT NULL AND resolved_at IS NOT NULL AND resolution_note IS NOT NULL))
);
CREATE INDEX ix_recon_exc_open ON recon_exception (created_at) WHERE status = 'OPEN';
ALTER TABLE adjustment
    ADD CONSTRAINT fk_adjustment_recon_exception
    FOREIGN KEY (recon_exception_id) REFERENCES recon_exception (id);

CREATE TABLE notification (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT      NOT NULL REFERENCES app_user (id),
    channel         TEXT        NOT NULL CHECK (channel IN ('SMS','PUSH','EMAIL')),
    template        TEXT        NOT NULL,
    payload         JSONB       NOT NULL DEFAULT '{}'::jsonb,
    source_event_id BIGINT      NOT NULL,       -- outbox_event.id
    status          TEXT        NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED','SENT','FAILED')),
    attempts        INTEGER     NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    last_error      TEXT,
    next_attempt_at TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at         TIMESTAMPTZ,
    CONSTRAINT ux_notification_source UNIQUE (source_event_id, channel)
);
CREATE INDEX ix_notification_user  ON notification (user_id, created_at DESC);
CREATE INDEX ix_notification_retry ON notification (next_attempt_at)
    WHERE status IN ('QUEUED','FAILED');

CREATE TABLE notification_pref (
    user_id    BIGINT      PRIMARY KEY REFERENCES app_user (id),
    sms        BOOLEAN     NOT NULL DEFAULT true,
    push       BOOLEAN     NOT NULL DEFAULT true,
    email      BOOLEAN     NOT NULL DEFAULT true,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TRIGGER trg_notification_pref_touch BEFORE UPDATE ON notification_pref
    FOR EACH ROW EXECUTE FUNCTION touch_updated_at();

-- ---------------------------------------------------------------------
-- 7. EXTRA TABLES (not in the original V1-V8)
-- ---------------------------------------------------------------------

-- OTP login/registration: 5 min expiry, 3 tries, 30 min lock
CREATE TABLE otp_challenge (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    mobile       VARCHAR(10) NOT NULL CHECK (mobile ~ '^[6-9][0-9]{9}$'),
    purpose      TEXT        NOT NULL CHECK (purpose IN ('REGISTER','LOGIN','PIN_RESET')),
    otp_hash     CHAR(64)    NOT NULL,
    attempts     INTEGER     NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 3),
    expires_at   TIMESTAMPTZ NOT NULL DEFAULT now() + INTERVAL '5 minutes',
    locked_until TIMESTAMPTZ,
    consumed_at  TIMESTAMPTZ,
    ip           INET,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_otp_mobile ON otp_challenge (mobile, created_at DESC);

-- Per-user daily counters for tier limits (monthly load = SUM over the month)
CREATE TABLE usage_counter (
    user_id     BIGINT  NOT NULL REFERENCES app_user (id),
    usage_date  DATE    NOT NULL,
    txn_count   INTEGER NOT NULL DEFAULT 0 CHECK (txn_count >= 0),
    p2p_amount  BIGINT  NOT NULL DEFAULT 0 CHECK (p2p_amount >= 0),
    load_amount BIGINT  NOT NULL DEFAULT 0 CHECK (load_amount >= 0),
    PRIMARY KEY (user_id, usage_date)
);

-- Known payees, used by the NEW_PAYEE_HIGH fraud rule
CREATE TABLE known_payee (
    user_id          BIGINT      NOT NULL REFERENCES app_user (id),
    payee_account_id BIGINT      NOT NULL REFERENCES account (id),
    first_paid_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_paid_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    pay_count        INTEGER     NOT NULL DEFAULT 1 CHECK (pay_count > 0),
    PRIMARY KEY (user_id, payee_account_id)
);

-- Statement generation requests (PDF / CSV)
CREATE TABLE statement_request (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id         BIGINT      NOT NULL REFERENCES app_user (id),
    account_id      BIGINT      NOT NULL REFERENCES account (id),
    period_from     DATE        NOT NULL,
    period_to       DATE        NOT NULL,
    format          TEXT        NOT NULL CHECK (format IN ('PDF','CSV')),
    status          TEXT        NOT NULL DEFAULT 'REQUESTED'
                    CHECK (status IN ('REQUESTED','GENERATING','READY','FAILED')),
    storage_key     TEXT,
    checksum_sha256 CHAR(64),
    error           TEXT,
    requested_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at    TIMESTAMPTZ,
    CONSTRAINT ck_statement_period CHECK (period_to >= period_from)
);
CREATE INDEX ix_statement_user ON statement_request (user_id, requested_at DESC);

-- Results of the nightly drift check (ML-06)
CREATE TABLE drift_check_run (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    started_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at       TIMESTAMPTZ,
    accounts_checked  INTEGER     NOT NULL DEFAULT 0,
    drifted_accounts  INTEGER     NOT NULL DEFAULT 0,
    global_imbalance  BIGINT      NOT NULL DEFAULT 0,
    status            TEXT        NOT NULL DEFAULT 'RUNNING'
                      CHECK (status IN ('RUNNING','OK','DRIFT_FOUND','FAILED'))
);

-- Kafka dead-letter store (notifications, outbox consumers)
CREATE TABLE dead_letter_event (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic       TEXT        NOT NULL,
    consumer    TEXT        NOT NULL,
    event_key   TEXT,
    payload     JSONB,
    error       TEXT,
    attempts    INTEGER     NOT NULL DEFAULT 0,
    status      TEXT        NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','REPLAYED','DISCARDED')),
    failed_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ
);
CREATE INDEX ix_dlq_open ON dead_letter_event (failed_at) WHERE status = 'OPEN';

-- Catalogue of RFC 9457 reason codes (ops console / docs / error mapping)
CREATE TABLE reason_code (
    code        TEXT    PRIMARY KEY,
    http_status INTEGER NOT NULL CHECK (http_status BETWEEN 100 AND 599),
    title       TEXT    NOT NULL,
    description TEXT
);

-- ShedLock: stops nightly jobs (drift, recon, hold expiry) running twice
CREATE TABLE shedlock (
    name       VARCHAR(64)  PRIMARY KEY,
    lock_until TIMESTAMPTZ  NOT NULL,
    locked_at  TIMESTAMPTZ  NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);

-- ---------------------------------------------------------------------
-- 8. REFERENCE DATA (seeds)
-- ---------------------------------------------------------------------

INSERT INTO tier (code, name, balance_cap, monthly_load_limit, p2p_daily_limit, txn_count_daily, p2p_allowed) VALUES
 ('BASIC', 'Basic (min KYC)', 1000000,  1000000,  0,       10, false),
 ('FULL',  'Full KYC',        20000000, 20000000, 5000000, 20, true);

INSERT INTO account (account_no, owner_type, owner_id, type, name, normal_side, allow_negative) VALUES
 ('PLT-1000', 'PLATFORM', NULL, 'BANK',             'Bank (test)',      'DEBIT',  false),
 ('PLT-1200', 'PLATFORM', NULL, 'GATEWAY_CLEARING', 'Gateway clearing', 'DEBIT',  false),
 ('PLT-2900', 'PLATFORM', NULL, 'SUSPENSE',         'Suspense',         'CREDIT', true),
 ('PLT-4100', 'PLATFORM', NULL, 'FEE_INCOME',       'MDR fee income',   'CREDIT', false),
 ('PLT-5100', 'PLATFORM', NULL, 'GATEWAY_FEES',     'Gateway fees',     'DEBIT',  false),
 ('PLT-5900', 'PLATFORM', NULL, 'ADJUSTMENT',       'Adjustments',      'DEBIT',  true);

-- params are starter values: tune them with the risk owner
INSERT INTO fraud_rule (code, description, weight, params) VALUES
 ('VELOCITY',      'Too many transfers in a short window',      30, '{"window_minutes":10,"max_txns":5}'),
 ('AMOUNT_SPIKE',  'Amount far above the user''s usual size',   35, '{"multiplier":5}'),
 ('NEW_PAYEE_HIGH','High amount to a first-time payee',         40, '{"min_amount_paise":200000}'),
 ('NEW_DEVICE',    'Transfer from a new or untrusted device',   25, '{"window_hours":24}'),
 ('GEO_MISMATCH',  'IP location differs from usual location',   20, '{}'),
 ('MULE_PATTERN',  'Many-in then quick-out pattern',            30, '{"fan_in":5,"window_hours":24}');

INSERT INTO risk_setting (key, value) VALUES
 ('REVIEW_THRESHOLD',        60),
 ('BLOCK_THRESHOLD',         90),
 ('FAIL_SAFE_REVIEW_ABOVE',  200000);

INSERT INTO reason_code (code, http_status, title, description) VALUES
 ('IDEMPOTENCY_KEY_REUSED',   422, 'Idempotency key reused',        'Same key sent with a different request body.'),
 ('IDEMPOTENCY_IN_PROGRESS',  409, 'Request in progress',           'A request with this key is still being processed.'),
 ('INSUFFICIENT_FUNDS',       422, 'Insufficient funds',            'Wallet balance is too low.'),
 ('INSUFFICIENT_AVAILABLE',   422, 'Insufficient available balance','Balance minus active holds is too low.'),
 ('LIMIT_EXCEEDED',           422, 'Limit exceeded',                'Tier balance, load, daily amount or count limit hit.'),
 ('KYC_REQUIRED',             403, 'KYC required',                  'Action needs a higher KYC tier.'),
 ('ACCOUNT_FROZEN',           403, 'Account frozen',                'The account is frozen.'),
 ('HOLD_EXPIRED',             409, 'Hold expired',                  'The 15 minute hold expired before capture.'),
 ('TRANSFER_UNDER_REVIEW',    202, 'Transfer under review',         'Held for manual fraud review.'),
 ('REFUND_NOT_ALLOWED',       422, 'Refund not allowed',            'Not a completed merchant payment.'),
 ('REFUND_WINDOW_EXPIRED',    422, 'Refund window expired',         'More than 30 days since payment.'),
 ('REFUND_EXCEEDS_ORIGINAL',  422, 'Refund exceeds original',       'Total refunds would exceed the original amount.'),
 ('OTP_INVALID',              401, 'Invalid OTP',                   'OTP wrong or expired.'),
 ('OTP_LOCKED',               429, 'OTP locked',                    '3 wrong tries; locked for 30 minutes.'),
 ('INVALID_SIGNATURE',        401, 'Invalid webhook signature',     'Gateway webhook signature check failed.'),
 ('MAKER_CHECKER_VIOLATION',  403, 'Maker and checker must differ', 'Same staff member cannot make and check.');

-- ---------------------------------------------------------------------
-- 9. ROLES & GRANTS
-- ---------------------------------------------------------------------

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'payledger_app') THEN
        CREATE ROLE payledger_app NOLOGIN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'payledger_readonly') THEN
        CREATE ROLE payledger_readonly NOLOGIN;
    END IF;
END $$;

GRANT USAGE ON SCHEMA payledger TO payledger_app, payledger_readonly;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA payledger TO payledger_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA payledger TO payledger_app;

-- Ledger protection (second layer behind the triggers)
REVOKE UPDATE, DELETE, TRUNCATE ON journal_entry, posting, audit_log FROM payledger_app;
REVOKE DELETE ON account, balance_snapshot, hold, adjustment FROM payledger_app;

GRANT SELECT ON ALL TABLES IN SCHEMA payledger TO payledger_readonly;
