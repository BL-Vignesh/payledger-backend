package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.CreateStatementRequest;
import com.bridgelabz.payledger.dto.PagedResponse;
import com.bridgelabz.payledger.dto.StatementEntriesPageResponse;
import com.bridgelabz.payledger.dto.StatementRequestResponse;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import com.bridgelabz.payledger.service.StatementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * Customer account statement query (paginated), generation, and PDF/CSV download endpoints.
 */
@RestController
@RequestMapping("/api/v1/statements")
@Tag(name = "Statements", description = "Paginated wallet statements and downloadable PDF/CSV exports")
@SecurityRequirement(name = "bearerAuth")
public class StatementController {

    private final StatementService statementService;
    private final KeycloakSecurityProperties securityProperties;

    public StatementController(
            StatementService statementService,
            KeycloakSecurityProperties securityProperties
    ) {
        this.statementService = statementService;
        this.securityProperties = securityProperties;
    }

    @Operation(
            summary = "Get paginated wallet statement entries",
            description = "Returns opening balance, period credits/debits, closing balance, and paginated ledger entries with running balances."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Statement summary and page returned",
                    content = @Content(schema = @Schema(implementation = StatementEntriesPageResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid date range or filter", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content)
    })
    @GetMapping("/entries")
    public ResponseEntity<StatementEntriesPageResponse> getStatementEntries(
            @Parameter(description = "Start date (UTC, inclusive, defaults to start of current month)", example = "2026-12-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "End date (UTC, inclusive, defaults to today)", example = "2026-12-09")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "Optional journal type filter (ALL, TOPUP, P2P_TRANSFER, MERCHANT_PAYMENT, etc.)", example = "ALL")
            @RequestParam(required = false, defaultValue = "ALL") String type,
            @Parameter(description = "Optional direction filter (ALL, CREDIT, DEBIT)", example = "ALL")
            @RequestParam(required = false, defaultValue = "ALL") String direction,
            @Parameter(description = "Zero-based page index", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size (1 to 100)", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Sort order by posting time (DESC or ASC)", example = "DESC")
            @RequestParam(defaultValue = "DESC") String sortDir,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(statementService.getStatementEntries(
                user, from, to, type, direction, page, size, sortDir));
    }

    @Operation(
            summary = "List generated statement requests (paginated)",
            description = "Returns a paginated history of PDF/CSV statement generation requests for the authenticated customer."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Paginated statement request history returned"),
            @ApiResponse(responseCode = "400", description = "Invalid page or size parameter", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping
    public ResponseEntity<PagedResponse<StatementRequestResponse>> listStatements(
            @Parameter(description = "Zero-based page index", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size (1 to 100)", example = "10")
            @RequestParam(defaultValue = "10") int size,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(statementService.listStatementRequests(user, page, size));
    }

    @Operation(
            summary = "Generate a downloadable PDF or CSV statement",
            description = "Creates a statement_request record, renders the requested PDF or CSV document, stores its SHA-256 checksum, and returns download metadata."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Statement generated and ready for download",
                    content = @Content(schema = @Schema(implementation = StatementRequestResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid period dates, range exceeding max-range-days, or unsupported format", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @PostMapping
    public ResponseEntity<StatementRequestResponse> createStatement(
            @Valid @RequestBody CreateStatementRequest request,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(statementService.createStatement(user, request));
    }

    @Operation(
            summary = "Get statement request status by ID",
            description = "Returns status, checksum, and download URL for a statement request owned by the authenticated user."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Statement request details returned",
                    content = @Content(schema = @Schema(implementation = StatementRequestResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Statement request belongs to another user or caller lacks permission", content = @Content),
            @ApiResponse(responseCode = "404", description = "Statement request not found", content = @Content)
    })
    @GetMapping("/{id}")
    public ResponseEntity<StatementRequestResponse> getStatement(
            @Parameter(description = "Statement request ID", example = "1")
            @PathVariable Long id,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        return ResponseEntity.ok(statementService.getStatementRequest(user, id));
    }

    @Operation(
            summary = "Download generated statement file (PDF or CSV)",
            description = "Streams the downloadable statement bytes with Content-Disposition attachment filename and X-Checksum-SHA256."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Statement file streamed",
                    content = {
                            @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")),
                            @Content(mediaType = "text/csv", schema = @Schema(type = "string"))
                    }
            ),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Statement request belongs to another user or caller lacks permission", content = @Content),
            @ApiResponse(responseCode = "404", description = "Statement request not found", content = @Content)
    })
    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> downloadStatement(
            @Parameter(description = "Statement request ID", example = "1")
            @PathVariable Long id,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        StatementService.DownloadedStatement downloaded = statementService.downloadStatement(user, id);
        return toFileResponse(downloaded);
    }

    @Operation(
            summary = "Direct one-step statement download (PDF or CSV)",
            description = "Generates, audits, and immediately streams a downloadable PDF or CSV account statement for the specified date range."
    )
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Statement file streamed directly",
                    content = {
                            @Content(mediaType = "application/pdf", schema = @Schema(type = "string", format = "binary")),
                            @Content(mediaType = "text/csv", schema = @Schema(type = "string"))
                    }
            ),
            @ApiResponse(responseCode = "400", description = "Invalid date range or unsupported format", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid Bearer access token", content = @Content),
            @ApiResponse(responseCode = "403", description = "Caller lacks CUSTOMER or MERCHANT role in customer realm", content = @Content)
    })
    @GetMapping("/download")
    public ResponseEntity<byte[]> exportDirect(
            @Parameter(description = "Start date (UTC, inclusive, defaults to start of current month)", example = "2026-12-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "End date (UTC, inclusive, defaults to today)", example = "2026-12-09")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "Export format (PDF or CSV)", example = "PDF")
            @RequestParam(defaultValue = "PDF") String format,
            Authentication authentication
    ) {
        CurrentUser user = CurrentUser.from(authentication, securityProperties);
        StatementService.DownloadedStatement downloaded = statementService.exportStatementDirect(user, from, to, format);
        return toFileResponse(downloaded);
    }

    private static ResponseEntity<byte[]> toFileResponse(StatementService.DownloadedStatement downloaded) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(downloaded.contentType());
        headers.setContentLength(downloaded.content().length);
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename(downloaded.filename(), StandardCharsets.UTF_8)
                        .build()
        );
        headers.setCacheControl(CacheControl.noStore());
        if (downloaded.checksumSha256() != null) {
            headers.set("X-Checksum-SHA256", downloaded.checksumSha256());
        }
        return ResponseEntity.ok().headers(headers).body(downloaded.content());
    }
}
