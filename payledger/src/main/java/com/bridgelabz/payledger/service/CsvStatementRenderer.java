package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.StatementEntryResponse;
import com.bridgelabz.payledger.dto.StatementSummaryResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Renders PayLedger wallet statements as RFC-4180 UTF-8 CSV files.
 */
@Component
public class CsvStatementRenderer implements StatementDocumentRenderer {

    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT;
    private static final MediaType CSV_MEDIA_TYPE = new MediaType("text", "csv", StandardCharsets.UTF_8);

    @Override
    public String format() {
        return "CSV";
    }

    @Override
    public MediaType contentType() {
        return CSV_MEDIA_TYPE;
    }

    @Override
    public String fileExtension() {
        return "csv";
    }

    @Override
    public byte[] render(StatementDocumentData data) {
        StatementSummaryResponse s = data.summary();
        StringBuilder out = new StringBuilder(2048);
        out.append("PayLedger Account Statement\n");
        out.append("Account,").append(csvCell(s.accountNo()))
                .append(",Owner,").append(csvCell(s.ownerName()))
                .append(",Currency,").append(csvCell(s.currency())).append('\n');
        out.append("Period From,").append(s.periodFrom())
                .append(",Period To,").append(s.periodTo()).append('\n');
        out.append("Opening Balance (INR),").append(formatRupees(s.openingBalancePaise()))
                .append(",Total Credits (INR),").append(formatRupees(s.totalCreditsPaise()))
                .append(",Total Debits (INR),").append(formatRupees(s.totalDebitsPaise()))
                .append(",Closing Balance (INR),").append(formatRupees(s.closingBalancePaise())).append('\n');
        out.append('\n');
        out.append("Posted At (UTC),Journal ID,Type,Direction,Counterparty,Reference ID,Memo,Amount (INR),Balance After (INR)\n");

        for (StatementEntryResponse row : data.entries()) {
            out.append(csvCell(ISO_UTC.format(row.postedAt().atOffset(ZoneOffset.UTC))))
                    .append(',').append(csvCell(row.journalId()))
                    .append(',').append(csvCell(row.type()))
                    .append(',').append(csvCell(row.direction()))
                    .append(',').append(csvCell(row.counterpartyName()))
                    .append(',').append(csvCell(row.referenceId()))
                    .append(',').append(csvCell(row.memo()))
                    .append(',').append(formatRupees(row.amountPaise()))
                    .append(',').append(formatRupees(row.balanceAfterPaise()))
                    .append('\n');
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String formatRupees(long paise) {
        long abs = Math.abs(paise);
        return String.format("%s%d.%02d", paise < 0 ? "-" : "", abs / 100, abs % 100);
    }

    private static String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String sanitized = value.replace("\r", " ").replace("\n", " ");
        boolean needsQuotes = sanitized.contains(",") || sanitized.contains("\"")
                || sanitized.startsWith("=") || sanitized.startsWith("+")
                || sanitized.startsWith("-") || sanitized.startsWith("@");
        if (sanitized.startsWith("=") || sanitized.startsWith("+") || sanitized.startsWith("@")) {
            sanitized = "'" + sanitized;
        }
        if (!needsQuotes) {
            return sanitized;
        }
        return '"' + sanitized.replace("\"", "\"\"") + '"';
    }
}
