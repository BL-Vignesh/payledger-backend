package com.bridgelabz.payledger.payment.repository;

import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository {

    long findAccountIdByAccountNo(String accountNo);

    long insertPaymentIntent(Long userId, long walletAccountId, long amountPaise,
                             String gateway, String orderId, UUID idempotencyKey);

    void markIntentCaptured(long intentId, String paymentId, long journalId);

    JournalIds postTopupJournal(long intentId, long clearingAccountId, long userWalletAccountId,
                              long amountPaise, String actorId);

    boolean existsWebhookEvent(String gateway, String eventId);

    Optional<IntentRow> findIntentByOrderId(String orderId);

    Optional<IntentRow> findIntentByOrderIdAndUserId(String orderId, Long userId);

    void insertWebhookLog(String gateway, String eventId, String eventType, Long intentId,
                          String payloadJson, String rawBody, String processResult);

    record JournalIds(long id, long journalNo) {
    }

    record IntentRow(long id, long walletAccountId, long amount, String status) {
    }
}
