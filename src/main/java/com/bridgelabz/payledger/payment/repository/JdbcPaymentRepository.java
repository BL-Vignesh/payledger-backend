package com.bridgelabz.payledger.payment.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcPaymentRepository implements PaymentRepository {

    private final JdbcClient jdbcClient;

    public JdbcPaymentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public long findAccountIdByAccountNo(String accountNo) {
        return jdbcClient.sql("""
                        SELECT id FROM payledger.account WHERE account_no = :accountNo
                        """)
                .param("accountNo", accountNo)
                .query(Long.class)
                .single();
    }

    @Override
    public long insertPaymentIntent(Long userId, long walletAccountId, long amountPaise,
                                    String gateway, String orderId, UUID idempotencyKey) {
        return jdbcClient.sql("""
                        INSERT INTO payledger.payment_intent
                            (user_id, wallet_account_id, amount, currency, gateway, gateway_order_id, status, idempotency_key)
                        VALUES
                            (:userId, :walletAccountId, :amount, 'INR', :gateway, :orderId, 'CREATED', :idemKey)
                        RETURNING id
                        """)
                .param("userId", userId)
                .param("walletAccountId", walletAccountId)
                .param("amount", amountPaise)
                .param("gateway", gateway)
                .param("orderId", orderId)
                .param("idemKey", idempotencyKey)
                .query(Long.class)
                .single();
    }

    @Override
    public void markIntentCaptured(long intentId, String paymentId, long journalId) {
        jdbcClient.sql("""
                        UPDATE payledger.payment_intent
                           SET status = 'CAPTURED',
                               gateway_payment_id = :paymentId,
                               journal_id = :journalId
                         WHERE id = :intentId
                        """)
                .param("paymentId", paymentId)
                .param("journalId", journalId)
                .param("intentId", intentId)
                .update();
    }

    @Override
    public JournalIds postTopupJournal(long intentId, long clearingAccountId, long userWalletAccountId,
                                     long amountPaise, String actorId) {
        JournalIds journalIds = jdbcClient.sql("""
                        INSERT INTO payledger.journal_entry
                            (type, reference_type, reference_id, actor_type, actor_id, memo)
                        VALUES
                            ('TOPUP', 'PAYMENT_INTENT', :refId, 'SYSTEM', :actorId, 'Wallet top-up via Razorpay test mode')
                        RETURNING id, journal_no
                        """)
                .param("refId", String.valueOf(intentId))
                .param("actorId", actorId)
                .query((rs, rowNum) -> new JournalIds(rs.getLong("id"), rs.getLong("journal_no")))
                .single();

        jdbcClient.sql("""
                        INSERT INTO payledger.posting (journal_id, account_id, direction, amount)
                        VALUES (:journalId, :accountId, 'DEBIT', :amount)
                        """)
                .param("journalId", journalIds.id())
                .param("accountId", clearingAccountId)
                .param("amount", amountPaise)
                .update();

        jdbcClient.sql("""
                        INSERT INTO payledger.posting (journal_id, account_id, direction, amount)
                        VALUES (:journalId, :accountId, 'CREDIT', :amount)
                        """)
                .param("journalId", journalIds.id())
                .param("accountId", userWalletAccountId)
                .param("amount", amountPaise)
                .update();

        return journalIds;
    }

    @Override
    public boolean existsWebhookEvent(String gateway, String eventId) {
        Boolean exists = jdbcClient.sql("""
                        SELECT EXISTS(
                            SELECT 1 FROM payledger.gateway_webhook_log
                             WHERE gateway = :gateway AND gateway_event_id = :eventId
                        )
                        """)
                .param("gateway", gateway)
                .param("eventId", eventId)
                .query(Boolean.class)
                .single();
        return Boolean.TRUE.equals(exists);
    }

    @Override
    public Optional<IntentRow> findIntentByOrderId(String orderId) {
        return jdbcClient.sql("""
                        SELECT id, wallet_account_id, amount, status
                          FROM payledger.payment_intent
                         WHERE gateway_order_id = :orderId
                        """)
                .param("orderId", orderId)
                .query((rs, rowNum) -> new IntentRow(
                        rs.getLong("id"),
                        rs.getLong("wallet_account_id"),
                        rs.getLong("amount"),
                        rs.getString("status")
                ))
                .optional();
    }

    @Override
    public Optional<IntentRow> findIntentByOrderIdAndUserId(String orderId, Long userId) {
        return jdbcClient.sql("""
                        SELECT id, wallet_account_id, amount, status
                          FROM payledger.payment_intent
                         WHERE gateway_order_id = :orderId
                           AND user_id = :userId
                        """)
                .param("orderId", orderId)
                .param("userId", userId)
                .query((rs, rowNum) -> new IntentRow(
                        rs.getLong("id"),
                        rs.getLong("wallet_account_id"),
                        rs.getLong("amount"),
                        rs.getString("status")
                ))
                .optional();
    }

    @Override
    public void insertWebhookLog(String gateway, String eventId, String eventType, Long intentId,
                                 String payloadJson, String rawBody, String processResult) {
        jdbcClient.sql("""
                        INSERT INTO payledger.gateway_webhook_log
                            (gateway, gateway_event_id, event_type, payment_intent_id, payload, raw_body, signature_ok, processed_at, process_result)
                        VALUES
                            (:gateway, :eventId, :eventType, :intentId, CAST(:payload AS jsonb), :rawBody, true, now(), :result)
                        """)
                .param("gateway", gateway)
                .param("eventId", eventId)
                .param("eventType", eventType)
                .param("intentId", intentId)
                .param("payload", payloadJson)
                .param("rawBody", rawBody)
                .param("result", processResult)
                .update();
    }
}
