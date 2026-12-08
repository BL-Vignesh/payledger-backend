package com.bridgelabz.payledger.wallet.repository;

import com.bridgelabz.payledger.wallet.WalletDtos.MerchantPayeeDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcWalletRepository implements WalletRepository {

    private final JdbcClient jdbcClient;

    public JdbcWalletRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public AccountSnapshotRow findUserWalletSnapshot(Long userId) {
        return jdbcClient.sql("""
                        SELECT a.id, a.account_no, a.status, bs.balance, bs.updated_at
                          FROM payledger.account a
                          JOIN payledger.balance_snapshot bs ON bs.account_id = a.id
                         WHERE a.owner_type = 'USER' AND a.owner_id = :userId AND a.type = 'USER_WALLET'
                        """)
                .param("userId", userId)
                .query((rs, rowNum) -> new AccountSnapshotRow(
                        rs.getLong("id"),
                        rs.getString("account_no"),
                        rs.getString("status"),
                        rs.getLong("balance"),
                        rs.getObject("updated_at", OffsetDateTime.class).toInstant().toString()
                ))
                .single();
    }

    @Override
    public TierRow findTierByCode(String tierCode) {
        return jdbcClient.sql("""
                        SELECT code, name, balance_cap, monthly_load_limit, p2p_daily_limit, txn_count_daily, p2p_allowed
                          FROM payledger.tier
                         WHERE code = :tierCode
                        """)
                .param("tierCode", tierCode)
                .query((rs, rowNum) -> new TierRow(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getLong("balance_cap"),
                        rs.getLong("monthly_load_limit"),
                        rs.getLong("p2p_daily_limit"),
                        rs.getInt("txn_count_daily"),
                        rs.getBoolean("p2p_allowed")
                ))
                .single();
    }

    @Override
    public long sumActiveHolds(long accountId) {
        return jdbcClient.sql("""
                        SELECT COALESCE(SUM(amount), 0)
                          FROM payledger.hold
                         WHERE account_id = :accountId AND status = 'ACTIVE'
                        """)
                .param("accountId", accountId)
                .query(Long.class)
                .single();
    }

    @Override
    public long sumMonthlyCapturedTopups(Long userId) {
        return jdbcClient.sql("""
                        SELECT COALESCE(SUM(amount), 0)
                          FROM payledger.payment_intent
                         WHERE user_id = :userId
                           AND status = 'CAPTURED'
                           AND created_at >= date_trunc('month', now())
                        """)
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    @Override
    public long sumP2pSentToday(long accountId) {
        return jdbcClient.sql("""
                        SELECT COALESCE(SUM(amount), 0)
                          FROM payledger.transfer
                         WHERE from_account_id = :accountId
                           AND type = 'P2P'
                           AND status IN ('HELD', 'UNDER_REVIEW', 'COMPLETED')
                           AND created_at >= date_trunc('day', now())
                        """)
                .param("accountId", accountId)
                .query(Long.class)
                .single();
    }

    @Override
    public int countTransfersToday(long accountId) {
        return jdbcClient.sql("""
                        SELECT COUNT(*)::int
                          FROM payledger.transfer
                         WHERE from_account_id = :accountId
                           AND status IN ('HELD', 'UNDER_REVIEW', 'COMPLETED')
                           AND created_at >= date_trunc('day', now())
                        """)
                .param("accountId", accountId)
                .query(Integer.class)
                .single();
    }

    @Override
    public long findUserWalletAccountId(Long userId) {
        return jdbcClient.sql("""
                        SELECT id FROM payledger.account
                         WHERE owner_type = 'USER' AND owner_id = :userId AND type = 'USER_WALLET'
                        """)
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    @Override
    public List<WalletTransactionDto> findRecentTransactions(long walletAccountId, Long userId, int limit) {
        return jdbcClient.sql("""
                        SELECT * FROM (
                            SELECT
                                'TXN' || t.transfer_no AS id,
                                t.type AS type,
                                CASE WHEN t.from_account_id = :accountId THEN 'DEBIT' ELSE 'CREDIT' END AS direction,
                                t.amount AS amount_paise,
                                t.fee AS fee_paise,
                                CASE WHEN t.from_account_id = :accountId THEN to_acc.name ELSE from_acc.name END AS counterparty_name,
                                t.note AS note,
                                t.status AS status,
                                t.fail_reason AS fail_reason_code,
                                err.description AS fail_reason_message,
                                t.created_at AS created_at,
                                t.idempotency_key::text AS idempotency_key,
                                CASE WHEN je.journal_no IS NOT NULL THEN 'JE-' || je.journal_no ELSE NULL END AS journal_id
                            FROM payledger.transfer t
                            JOIN payledger.account from_acc ON from_acc.id = t.from_account_id
                            JOIN payledger.account to_acc ON to_acc.id = t.to_account_id
                            LEFT JOIN payledger.journal_entry je ON je.id = t.journal_id
                            LEFT JOIN payledger.reason_code err ON err.code = t.fail_reason
                            WHERE t.from_account_id = :accountId OR t.to_account_id = :accountId

                            UNION ALL

                            SELECT
                                'TOP' || pi.id AS id,
                                'TOPUP' AS type,
                                'CREDIT' AS direction,
                                pi.amount AS amount_paise,
                                0::bigint AS fee_paise,
                                'Added from bank (test mode)' AS counterparty_name,
                                NULL AS note,
                                CASE pi.status
                                    WHEN 'CAPTURED' THEN 'COMPLETED'
                                    WHEN 'FAILED' THEN 'FAILED'
                                    WHEN 'EXPIRED' THEN 'FAILED'
                                    ELSE 'INITIATED'
                                END AS status,
                                pi.failure_reason AS fail_reason_code,
                                NULL AS fail_reason_message,
                                pi.created_at AS created_at,
                                pi.idempotency_key::text AS idempotency_key,
                                CASE WHEN je.journal_no IS NOT NULL THEN 'JE-' || je.journal_no ELSE NULL END AS journal_id
                            FROM payledger.payment_intent pi
                            LEFT JOIN payledger.journal_entry je ON je.id = pi.journal_id
                            WHERE pi.user_id = :userId
                        ) combined
                        ORDER BY created_at DESC
                        LIMIT :limit
                        """)
                .param("accountId", walletAccountId)
                .param("userId", userId)
                .param("limit", limit)
                .query((rs, rowNum) -> new WalletTransactionDto(
                        rs.getString("id"),
                        rs.getString("type"),
                        rs.getString("direction"),
                        rs.getLong("amount_paise"),
                        rs.getLong("fee_paise"),
                        rs.getString("counterparty_name"),
                        rs.getString("note"),
                        rs.getString("status"),
                        rs.getString("fail_reason_code"),
                        rs.getString("fail_reason_message"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant().toString(),
                        rs.getString("idempotency_key"),
                        rs.getString("journal_id"),
                        List.of(),
                        null
                ))
                .list();
    }

    @Override
    public List<MerchantPayeeDto> findActiveMerchants() {
        return jdbcClient.sql("""
                        SELECT m.id::text AS id,
                               a.account_no AS wallet_id,
                               m.name,
                               m.category,
                               m.mdr_bps,
                               mq.qr_payload
                          FROM payledger.merchant m
                          JOIN payledger.merchant_qr mq ON mq.merchant_id = m.id AND mq.active = true
                          JOIN payledger.account a ON a.owner_type = 'MERCHANT' AND a.owner_id = m.id AND a.type = 'MERCHANT'
                         WHERE m.status = 'ACTIVE'
                         ORDER BY m.id
                        """)
                .query((rs, rowNum) -> new MerchantPayeeDto(
                        rs.getString("id"),
                        rs.getString("wallet_id"),
                        rs.getString("name"),
                        rs.getString("category"),
                        rs.getInt("mdr_bps"),
                        rs.getString("qr_payload")
                ))
                .list();
    }

    @Override
    public Optional<MerchantAccountRow> findActiveMerchantById(long merchantId) {
        return jdbcClient.sql("""
                        SELECT m.id AS merchant_id,
                               m.name,
                               m.mdr_bps,
                               a.id AS account_id,
                               a.account_no
                          FROM payledger.merchant m
                          JOIN payledger.account a ON a.owner_type = 'MERCHANT' AND a.owner_id = m.id AND a.type = 'MERCHANT'
                         WHERE m.id = :merchantId
                           AND m.status = 'ACTIVE'
                           AND a.status = 'ACTIVE'
                        """)
                .param("merchantId", merchantId)
                .query((rs, rowNum) -> new MerchantAccountRow(
                        rs.getLong("merchant_id"),
                        rs.getString("name"),
                        rs.getInt("mdr_bps"),
                        rs.getLong("account_id"),
                        rs.getString("account_no")
                ))
                .optional();
    }

    @Override
    public long findPlatformFeeAccountId() {
        return jdbcClient.sql("""
                        SELECT id FROM payledger.account WHERE account_no = 'PLT-4100'
                        """)
                .query(Long.class)
                .single();
    }

    @Override
    public Optional<String> findIdempotencyResponse(String scope, UUID idempotencyKey) {
        return jdbcClient.sql("""
                        SELECT response_body::text
                          FROM payledger.idempotency_record
                         WHERE scope = :scope
                           AND idem_key = :idemKey
                           AND status = 'COMPLETED'
                        """)
                .param("scope", scope)
                .param("idemKey", idempotencyKey)
                .query(String.class)
                .optional();
    }

    @Override
    public void saveIdempotencyResponse(String scope, UUID idempotencyKey, String endpoint,
                                        String requestHash, int responseCode, String responseBodyJson) {
        jdbcClient.sql("""
                        INSERT INTO payledger.idempotency_record
                            (scope, idem_key, endpoint, request_hash, status, response_code, response_body)
                        VALUES
                            (:scope, :idemKey, :endpoint, :requestHash, 'COMPLETED', :responseCode, CAST(:responseBody AS jsonb))
                        ON CONFLICT (scope, idem_key) DO UPDATE
                           SET status = 'COMPLETED',
                               response_code = EXCLUDED.response_code,
                               response_body = EXCLUDED.response_body
                        """)
                .param("scope", scope)
                .param("idemKey", idempotencyKey)
                .param("endpoint", endpoint)
                .param("requestHash", requestHash)
                .param("responseCode", responseCode)
                .param("responseBody", responseBodyJson)
                .update();
    }

    @Override
    public Optional<Long> findActiveUserIdByIdentifier(String identifier) {
        return jdbcClient.sql("""
                        SELECT id
                          FROM payledger.app_user
                         WHERE status = 'ACTIVE'
                           AND (
                                LOWER(email) = LOWER(:identifier)
                             OR LOWER(SPLIT_PART(email, '@', 1)) = LOWER(:identifier)
                             OR LOWER(name) = LOWER(:identifier)
                           )
                         ORDER BY id
                         LIMIT 1
                        """)
                .param("identifier", identifier)
                .query(Long.class)
                .optional();
    }

    @Override
    public TransferPostResult executeMerchantTransfer(
            long fromAccountId,
            long toAccountId,
            long feeAccountId,
            long amountPaise,
            long feePaise,
            UUID idempotencyKey,
            long initiatedByUserId,
            String note) {
        return executeTransferCore(
                "MERCHANT",
                "MERCHANT_PAYMENT",
                "MERCHANT_PAYMENT",
                fromAccountId,
                toAccountId,
                feeAccountId,
                amountPaise,
                feePaise,
                idempotencyKey,
                initiatedByUserId,
                note,
                "Merchant QR payment"
        );
    }

    @Override
    public TransferPostResult executeP2pTransfer(
            long fromAccountId,
            long toAccountId,
            long amountPaise,
            UUID idempotencyKey,
            long initiatedByUserId,
            String note) {
        return executeTransferCore(
                "P2P",
                "TRANSFER",
                "P2P_TRANSFER",
                fromAccountId,
                toAccountId,
                null,
                amountPaise,
                0L,
                idempotencyKey,
                initiatedByUserId,
                note,
                "P2P transfer"
        );
    }

    private TransferPostResult executeTransferCore(
            String transferType,
            String holdReasonType,
            String journalType,
            long fromAccountId,
            long toAccountId,
            Long feeAccountId,
            long amountPaise,
            long feePaise,
            UUID idempotencyKey,
            long initiatedByUserId,
            String note,
            String labelPrefix) {
        record TransferRow(long id, long transferNo, String createdAt) {}

        TransferRow transferRow = jdbcClient.sql("""
                        INSERT INTO payledger.transfer
                            (type, from_account_id, to_account_id, amount, fee, note, status, saga_step, idempotency_key, initiated_by)
                        VALUES
                            (:transferType, :fromAccountId, :toAccountId, :amount, :fee, :note, 'INITIATED', 'VALIDATE', :idemKey, :initiatedBy)
                        RETURNING id, transfer_no, created_at
                        """)
                .param("transferType", transferType)
                .param("fromAccountId", fromAccountId)
                .param("toAccountId", toAccountId)
                .param("amount", amountPaise)
                .param("fee", feePaise)
                .param("note", note)
                .param("idemKey", idempotencyKey)
                .param("initiatedBy", initiatedByUserId)
                .query((rs, rowNum) -> new TransferRow(
                        rs.getLong("id"),
                        rs.getLong("transfer_no"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant().toString()
                ))
                .single();

        long holdId = jdbcClient.sql("""
                        INSERT INTO payledger.hold (account_id, amount, reason_type, reason_id, status)
                        VALUES (:accountId, :amount, :reasonType, :reasonId, 'ACTIVE')
                        RETURNING id
                        """)
                .param("accountId", fromAccountId)
                .param("amount", amountPaise)
                .param("reasonType", holdReasonType)
                .param("reasonId", transferRow.id())
                .query(Long.class)
                .single();

        record JournalRow(long id, long journalNo) {}
        JournalRow journalRow = jdbcClient.sql("""
                        INSERT INTO payledger.journal_entry
                            (type, reference_type, reference_id, actor_type, actor_id, memo)
                        VALUES
                            (:journalType, 'TRANSFER', :refId, 'USER', :actorId, :memo)
                        RETURNING id, journal_no
                        """)
                .param("journalType", journalType)
                .param("refId", String.valueOf(transferRow.id()))
                .param("actorId", String.valueOf(initiatedByUserId))
                .param("memo", labelPrefix + " TXN" + transferRow.transferNo())
                .query((rs, rowNum) -> new JournalRow(rs.getLong("id"), rs.getLong("journal_no")))
                .single();

        jdbcClient.sql("""
                        INSERT INTO payledger.posting (journal_id, account_id, direction, amount)
                        VALUES (:journalId, :accountId, 'DEBIT', :amount)
                        """)
                .param("journalId", journalRow.id())
                .param("accountId", fromAccountId)
                .param("amount", amountPaise)
                .update();

        long netRecipientPaise = amountPaise - feePaise;
        jdbcClient.sql("""
                        INSERT INTO payledger.posting (journal_id, account_id, direction, amount)
                        VALUES (:journalId, :accountId, 'CREDIT', :amount)
                        """)
                .param("journalId", journalRow.id())
                .param("accountId", toAccountId)
                .param("amount", netRecipientPaise)
                .update();

        if (feePaise > 0 && feeAccountId != null) {
            jdbcClient.sql("""
                            INSERT INTO payledger.posting (journal_id, account_id, direction, amount)
                            VALUES (:journalId, :accountId, 'CREDIT', :amount)
                            """)
                    .param("journalId", journalRow.id())
                    .param("accountId", feeAccountId)
                    .param("amount", feePaise)
                    .update();
        }

        jdbcClient.sql("""
                        UPDATE payledger.hold
                           SET status = 'CAPTURED',
                               closed_at = now()
                         WHERE id = :holdId
                        """)
                .param("holdId", holdId)
                .update();

        jdbcClient.sql("""
                        UPDATE payledger.transfer
                           SET status = 'COMPLETED',
                               saga_step = 'DONE',
                               hold_id = :holdId,
                               journal_id = :journalId
                         WHERE id = :transferId
                        """)
                .param("holdId", holdId)
                .param("journalId", journalRow.id())
                .param("transferId", transferRow.id())
                .update();

        List<String[]> steps = List.of(
                new String[]{"Validate request and limits", "OK", "Active wallet & balance verified"},
                new String[]{"Place hold on funds", "OK", "Hold #" + holdId + " placed"},
                new String[]{"Fraud check", "OK", labelPrefix + " cleared"},
                new String[]{"Post journal to ledger", "OK", "JE-" + journalRow.journalNo()},
                new String[]{"Capture hold and complete", "OK", "TXN" + transferRow.transferNo() + " completed"}
        );
        for (String[] step : steps) {
            jdbcClient.sql("""
                            INSERT INTO payledger.saga_step_log (transfer_id, step, outcome, detail)
                            VALUES (:transferId, :step, :outcome, :detail)
                            """)
                    .param("transferId", transferRow.id())
                    .param("step", step[0])
                    .param("outcome", step[1])
                    .param("detail", step[2])
                    .update();
        }

        return new TransferPostResult(
                transferRow.id(),
                transferRow.transferNo(),
                journalRow.id(),
                journalRow.journalNo(),
                transferRow.createdAt()
        );
    }
}
