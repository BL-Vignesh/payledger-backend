-- Add transaction number column to payment_intent
ALTER TABLE payledger.payment_intent
ADD COLUMN transaction_no BIGINT;

-- Generate transaction numbers for existing top-ups
-- using the same sequence as transfer.transfer_no
UPDATE payledger.payment_intent
SET transaction_no = nextval(
    pg_get_serial_sequence(
        'payledger.transfer',
        'transfer_no'
    )::regclass
);

-- Use the shared sequence for future top-ups
ALTER TABLE payledger.payment_intent
ALTER COLUMN transaction_no
SET DEFAULT nextval(
    pg_get_serial_sequence(
        'payledger.transfer',
        'transfer_no'
    )::regclass
);

-- Ensure every top-up has a transaction number
ALTER TABLE payledger.payment_intent
ALTER COLUMN transaction_no SET NOT NULL;

-- Prevent duplicate transaction numbers
ALTER TABLE payledger.payment_intent
ADD CONSTRAINT uk_payment_intent_transaction_no
UNIQUE (transaction_no);