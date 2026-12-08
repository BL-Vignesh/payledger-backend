-- Seed sample merchants, active QR payloads, and merchant ledger accounts

DO $$
DECLARE
    v_user_id     BIGINT;
    v_merchant_id BIGINT;
    m             RECORD;
BEGIN
    FOR m IN
        SELECT * FROM (VALUES
            ('9000000001', 'Campus Canteen',       'merchant.campus@payledger.in',    'Food',       0,   'pl://pay/M701', 'AC10047'),
            ('9000000002', 'BookNook Stationers',  'merchant.booknook@payledger.in',  'Stationery', 0,   'pl://pay/M702', 'AC10048'),
            ('9000000003', 'Metro Mart',           'merchant.metromart@payledger.in', 'Grocery',    150, 'pl://pay/M703', 'AC10049'),
            ('9000000004', 'QuickCab Rides',       'merchant.quickcab@payledger.in',  'Mobility',   100, 'pl://pay/M704', 'AC10050'),
            ('9000000005', 'Kettle & Cup Cafe',    'merchant.kettle@payledger.in',    'Food',       0,   'pl://pay/M705', 'AC10051'),
            ('9000000006', 'PixelPlay Arcade',     'merchant.pixelplay@payledger.in', 'Gaming',     200, 'pl://pay/M706', 'AC10052')
        ) AS t(mobile, name, email, category, mdr_bps, qr_payload, account_no)
    LOOP
        INSERT INTO payledger.app_user (mobile, name, email, tier_code, kyc_status, status)
        VALUES (m.mobile, m.name, m.email, 'FULL', 'APPROVED', 'ACTIVE')
        ON CONFLICT (mobile) DO NOTHING;

        SELECT id INTO v_user_id
          FROM payledger.app_user
         WHERE mobile = m.mobile;

        SELECT merchant_id INTO v_merchant_id
          FROM payledger.merchant_qr
         WHERE qr_payload = m.qr_payload;

        IF v_merchant_id IS NULL THEN
            INSERT INTO payledger.merchant (owner_user_id, name, category, mdr_bps, status)
            VALUES (v_user_id, m.name, m.category, m.mdr_bps, 'ACTIVE')
            RETURNING id INTO v_merchant_id;

            INSERT INTO payledger.merchant_qr (merchant_id, qr_payload, active)
            VALUES (v_merchant_id, m.qr_payload, true);
        END IF;

        IF NOT EXISTS (
            SELECT 1 FROM payledger.account
             WHERE owner_type = 'MERCHANT' AND owner_id = v_merchant_id AND type = 'MERCHANT'
        ) THEN
            INSERT INTO payledger.account
                (account_no, owner_type, owner_id, type, name, normal_side, allow_negative)
            VALUES
                (m.account_no, 'MERCHANT', v_merchant_id, 'MERCHANT', m.name, 'CREDIT', false);
        END IF;
    END LOOP;
END $$;
