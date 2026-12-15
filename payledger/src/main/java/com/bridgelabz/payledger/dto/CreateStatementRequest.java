package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;

/**
 * Request payload to generate a downloadable PDF or CSV account statement.
 */
@Schema(description = "Statement generation request payload")
public record CreateStatementRequest(
        @Schema(description = "Statement period start date (UTC, inclusive)", example = "2026-12-01")
        @NotNull(message = "periodFrom is required")
        LocalDate periodFrom,

        @Schema(description = "Statement period end date (UTC, inclusive)", example = "2026-12-09")
        @NotNull(message = "periodTo is required")
        LocalDate periodTo,

        @Schema(description = "Export format (PDF or CSV)", example = "PDF", allowableValues = {"PDF", "CSV"})
        @NotNull(message = "format is required")
        @Pattern(regexp = "(?i)^(PDF|CSV)$", message = "format must be PDF or CSV")
        String format
) {
}
