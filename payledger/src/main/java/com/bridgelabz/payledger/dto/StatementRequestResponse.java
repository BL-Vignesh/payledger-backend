package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Generated statement request status and download metadata.
 */
@Schema(description = "Account statement generation record")
public record StatementRequestResponse(
        @Schema(description = "Statement request ID", example = "12")
        Long id,
        @Schema(description = "Wallet account number", example = "AC10001")
        String accountNo,
        @Schema(description = "Period start date", example = "2026-12-01")
        LocalDate periodFrom,
        @Schema(description = "Period end date", example = "2026-12-09")
        LocalDate periodTo,
        @Schema(description = "Statement format (PDF or CSV)", example = "PDF")
        String format,
        @Schema(description = "Generation status (REQUESTED, GENERATING, READY, FAILED)", example = "READY")
        String status,
        @Schema(description = "SHA-256 checksum of the generated document")
        String checksumSha256,
        @Schema(description = "Failure error details when status is FAILED")
        String error,
        @Schema(description = "Request creation timestamp")
        Instant requestedAt,
        @Schema(description = "Generation completion timestamp")
        Instant completedAt,
        @Schema(description = "Relative download endpoint path", example = "/api/v1/statements/12/download")
        String downloadUrl
) {
}
