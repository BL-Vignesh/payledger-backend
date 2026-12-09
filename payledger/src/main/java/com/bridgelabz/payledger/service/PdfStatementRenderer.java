package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.StatementEntryResponse;
import com.bridgelabz.payledger.dto.StatementSummaryResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java multi-page PDF 1.4 renderer producing A4 wallet account statements with
 * summary totals, tabular ledger entries, and page footers without third-party dependencies.
 */
@Component
public class PdfStatementRenderer implements StatementDocumentRenderer {

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);
    private static final int ROWS_FIRST_PAGE = 28;
    private static final int ROWS_CONTINUATION_PAGE = 36;

    @Override
    public String format() {
        return "PDF";
    }

    @Override
    public MediaType contentType() {
        return MediaType.APPLICATION_PDF;
    }

    @Override
    public String fileExtension() {
        return "pdf";
    }

    @Override
    public byte[] render(StatementDocumentData data) {
        List<List<StatementEntryResponse>> pageSlices = paginateEntries(data.entries());
        int totalPages = pageSlices.size();

        // Object layout:
        // 1: Catalog, 2: Pages, 3: Helvetica (/F1), 4: Helvetica-Bold (/F2),
        // then per page i (0..totalPages-1): pageObjId = 5 + i*2, contentObjId = 6 + i*2
        List<byte[]> objects = new ArrayList<>(4 + totalPages * 2);
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < totalPages; i++) {
            if (i > 0) {
                kids.append(' ');
            }
            kids.append(5 + i * 2).append(" 0 R");
        }

        objects.add("<< /Type /Catalog /Pages 2 0 R >>".getBytes(StandardCharsets.US_ASCII));
        objects.add(("<< /Type /Pages /Kids [" + kids + "] /Count " + totalPages + " >>")
                .getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"
                .getBytes(StandardCharsets.US_ASCII));
        objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"
                .getBytes(StandardCharsets.US_ASCII));

        for (int i = 0; i < totalPages; i++) {
            int pageObjId = 5 + i * 2;
            int contentObjId = pageObjId + 1;
            String pageDict = "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                    + "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> "
                    + "/Contents " + contentObjId + " 0 R >>";
            objects.add(pageDict.getBytes(StandardCharsets.US_ASCII));

            byte[] streamBytes = buildPageStream(data.summary(), pageSlices.get(i), i + 1, totalPages);
            String streamHeader = "<< /Length " + streamBytes.length + " >>\nstream\n";
            String streamFooter = "\nendstream";
            ByteArrayOutputStream objOut = new ByteArrayOutputStream(streamBytes.length + 64);
            objOut.writeBytes(streamHeader.getBytes(StandardCharsets.US_ASCII));
            objOut.writeBytes(streamBytes);
            objOut.writeBytes(streamFooter.getBytes(StandardCharsets.US_ASCII));
            objects.add(objOut.toByteArray());
        }

        return assemblePdfDocument(objects);
    }

    private static List<List<StatementEntryResponse>> paginateEntries(List<StatementEntryResponse> entries) {
        List<List<StatementEntryResponse>> pages = new ArrayList<>();
        if (entries.isEmpty()) {
            pages.add(List.of());
            return pages;
        }
        int idx = 0;
        int firstEnd = Math.min(entries.size(), ROWS_FIRST_PAGE);
        pages.add(entries.subList(idx, firstEnd));
        idx = firstEnd;
        while (idx < entries.size()) {
            int nextEnd = Math.min(entries.size(), idx + ROWS_CONTINUATION_PAGE);
            pages.add(entries.subList(idx, nextEnd));
            idx = nextEnd;
        }
        return pages;
    }

    private static byte[] buildPageStream(
            StatementSummaryResponse summary,
            List<StatementEntryResponse> rows,
            int pageNumber,
            int totalPages
    ) {
        StringBuilder sb = new StringBuilder(4096);
        int y = 795;

        // Top banner on every page; full summary metadata on page 1
        drawText(sb, "F2", 15, 40, y, "PayLedger Account Statement");
        drawText(sb, "F1", 9, 430, y, "Account: " + summary.accountNo());
        y -= 18;
        drawRule(sb, 40, 555, y);
        y -= 18;

        if (pageNumber == 1) {
            drawText(sb, "F1", 9, 40, y, "Account Holder: " + truncate(summary.ownerName(), 36));
            drawText(sb, "F1", 9, 320, y, "Period: " + summary.periodFrom() + " to " + summary.periodTo() + " (UTC)");
            y -= 16;
            drawText(sb, "F2", 9, 40, y, "Opening: " + formatInrAscii(summary.openingBalancePaise()));
            drawText(sb, "F2", 9, 175, y, "Credits: " + formatInrAscii(summary.totalCreditsPaise()));
            drawText(sb, "F2", 9, 310, y, "Debits: " + formatInrAscii(summary.totalDebitsPaise()));
            drawText(sb, "F2", 9, 435, y, "Closing: " + formatInrAscii(summary.closingBalancePaise()));
            y -= 14;
            drawRule(sb, 40, 555, y);
            y -= 18;
        }

        // Table column headers
        drawText(sb, "F2", 8, 40, y, "Date (UTC)");
        drawText(sb, "F2", 8, 128, y, "Journal");
        drawText(sb, "F2", 8, 190, y, "Type");
        drawText(sb, "F2", 8, 255, y, "Counterparty");
        drawText(sb, "F2", 8, 375, y, "Dir");
        drawText(sb, "F2", 8, 412, y, "Amount (INR)");
        drawText(sb, "F2", 8, 492, y, "Balance (INR)");
        y -= 6;
        drawRule(sb, 40, 555, y);
        y -= 14;

        if (rows.isEmpty()) {
            drawText(sb, "F1", 9, 40, y, "No ledger postings recorded during this period.");
        } else {
            for (StatementEntryResponse row : rows) {
                drawText(sb, "F1", 8, 40, y, TS_FMT.format(row.postedAt()));
                drawText(sb, "F1", 8, 128, y, truncate(row.journalId(), 12));
                drawText(sb, "F1", 8, 190, y, truncate(shortType(row.type()), 12));
                drawText(sb, "F1", 8, 255, y, truncate(row.counterpartyName(), 22));
                drawText(sb, "F1", 8, 375, y, truncate(row.direction(), 6));
                drawText(sb, "F1", 8, 412, y, formatAmountPlain(row.amountPaise()));
                drawText(sb, "F1", 8, 492, y, formatAmountPlain(row.balanceAfterPaise()));
                y -= 16;
            }
        }

        // Footer
        drawRule(sb, 40, 555, 48);
        drawText(sb, "F1", 8, 40, 34, "Generated by PayLedger Ledger Service");
        drawText(sb, "F1", 8, 495, 34, "Page " + pageNumber + " of " + totalPages);

        return sb.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] assemblePdfDocument(List<byte[]> objects) {
        ByteArrayOutputStream pdf = new ByteArrayOutputStream(8192);
        pdf.writeBytes("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII));

        int[] offsets = new int[objects.size() + 1];
        for (int i = 0; i < objects.size(); i++) {
            int objNum = i + 1;
            offsets[objNum] = pdf.size();
            pdf.writeBytes((objNum + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
            pdf.writeBytes(objects.get(i));
            pdf.writeBytes("\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        }

        int xrefPos = pdf.size();
        StringBuilder xref = new StringBuilder();
        xref.append("xref\n0 ").append(objects.size() + 1).append('\n');
        xref.append("0000000000 65535 f \n");
        for (int i = 1; i <= objects.size(); i++) {
            xref.append(String.format("%010d 00000 n \n", offsets[i]));
        }
        xref.append("trailer\n<< /Size ").append(objects.size() + 1)
                .append(" /Root 1 0 R >>\nstartxref\n")
                .append(xrefPos)
                .append("\n%%EOF\n");
        pdf.writeBytes(xref.toString().getBytes(StandardCharsets.US_ASCII));
        return pdf.toByteArray();
    }

    private static void drawText(StringBuilder sb, String fontKey, int size, int x, int y, String text) {
        sb.append("BT /").append(fontKey).append(' ').append(size).append(" Tf ")
                .append(x).append(' ').append(y).append(" Td (")
                .append(escapePdfText(text))
                .append(") Tj ET\n");
    }

    private static void drawRule(StringBuilder sb, int x1, int x2, int y) {
        sb.append("0.6 w ").append(x1).append(' ').append(y).append(" m ")
                .append(x2).append(' ').append(y).append(" l S\n");
    }

    private static String escapePdfText(String raw) {
        if (raw == null) {
            return "";
        }
        String normalized = raw.replace("₹", "INR ").replace("•", "*");
        StringBuilder clean = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (ch < 32 || ch > 126) {
                clean.append(' ');
            } else if (ch == '(' || ch == ')' || ch == '\\') {
                clean.append('\\').append(ch);
            } else {
                clean.append(ch);
            }
        }
        return clean.toString();
    }

    private static String shortType(String type) {
        if (type == null) {
            return "";
        }
        return switch (type) {
            case "MERCHANT_PAYMENT" -> "MERCHANT";
            case "P2P_TRANSFER" -> "P2P";
            case "MERCHANT_REFUND" -> "REFUND";
            default -> type;
        };
    }

    private static String formatInrAscii(long paise) {
        return "INR " + formatAmountPlain(paise);
    }

    private static String formatAmountPlain(long paise) {
        long abs = Math.abs(paise);
        return String.format("%s%d.%02d", paise < 0 ? "-" : "", abs / 100, abs % 100);
    }

    private static String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen - 1) + ".";
    }
}
