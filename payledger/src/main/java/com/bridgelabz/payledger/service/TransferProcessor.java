package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.SendMoneyRequest;
import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;

import java.util.UUID;

/**
 * Strategy contract for executing idempotent wallet transfers (P2P, Merchant QR, etc.).
 */
public interface TransferProcessor {

    /**
     * Transfer type discriminator handled by this processor (for example {@code P2P} or {@code MERCHANT}).
     */
    String type();

    /**
     * Executes or replays the transfer within an active database transaction.
     */
    SendMoneyResponse process(AppUser sender, Account senderWallet, UUID idempotencyKey, SendMoneyRequest request);
}
