package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

/**
 * Period opening, activity totals, and closing balance summary for a wallet statement.
 */
@Schema(description = "Statement period summary")
public record StatementSummaryResponse(
        @Schema(description = "Wallet account number", example = "AC10001")
        String accountNo,
        @Schema(description = "Account holder name", example = "Customer Test")
        String ownerName,
        @Schema(description = "Currency code", example = "INR")
        String currency,
        @Schema(description = "Period start date", example = "2026-12-01")
        LocalDate periodFrom,
        @Schema(description = "Period end date", example = "2026-12-09")
        LocalDate periodTo,
        @Schema(description = "Balance before periodFrom in paise", example = "0")
        long openingBalancePaise,
        @Schema(description = "Total credits in period in paise", example = "702000")
        long totalCreditsPaise,
        @Schema(description = "Total debits in period in paise", example = "81200")
        long totalDebitsPaise,
        @Schema(description = "Closing balance at end of periodTo in paise", example = "620800")
        long closingBalancePaise,
        @Schema(description = "Total postings inside the statement period", example = "12")
        long totalEntries
) {
}
