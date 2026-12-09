package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.StatementEntryResponse;
import com.bridgelabz.payledger.dto.StatementSummaryResponse;
import org.springframework.http.MediaType;

import java.util.List;

/**
 * Strategy interface for rendering downloadable account statements (CSV, PDF, etc.).
 */
public interface StatementDocumentRenderer {

    String format();

    MediaType contentType();

    String fileExtension();

    byte[] render(StatementDocumentData data);

    record StatementDocumentData(
            StatementSummaryResponse summary,
            List<StatementEntryResponse> entries
    ) {
    }
}
