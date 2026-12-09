package com.bridgelabz.payledger.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Reusable page wrapper for paginated PayLedger API responses.
 */
@Schema(description = "Paginated response envelope")
public record PagedResponse<T>(
        @Schema(description = "Items on the requested page")
        List<T> items,
        @Schema(description = "Zero-based page index", example = "0")
        int page,
        @Schema(description = "Requested page size", example = "20")
        int size,
        @Schema(description = "Total matching records across all pages", example = "42")
        long totalElements,
        @Schema(description = "Total number of pages", example = "3")
        int totalPages,
        @Schema(description = "True when a next page is available", example = "true")
        boolean hasNext,
        @Schema(description = "True when a previous page is available", example = "false")
        boolean hasPrevious
) {
    public static <T> PagedResponse<T> from(Page<T> springPage) {
        return new PagedResponse<>(
                springPage.getContent(),
                springPage.getNumber(),
                springPage.getSize(),
                springPage.getTotalElements(),
                springPage.getTotalPages(),
                springPage.hasNext(),
                springPage.hasPrevious()
        );
    }
}
