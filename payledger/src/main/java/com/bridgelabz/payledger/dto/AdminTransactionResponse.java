package com.bridgelabz.payledger.dto;

import java.time.Instant;

public record AdminTransactionResponse(
        Instant date,
        String transactionId,
        String type,
        String from,
        String to,
        Long amount,
        String status,
        String journalNumber
) {
}