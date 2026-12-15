package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Paginated statement entries along with period opening/closing summary.
 */
@Schema(description = "Paginated wallet statement entries with period balance summary")
public record StatementEntriesPageResponse(
        @Schema(description = "Period opening/closing balance summary")
        StatementSummaryResponse summary,
        @Schema(description = "Paginated statement ledger entries")
        PagedResponse<StatementEntryResponse> entries
) {
}
