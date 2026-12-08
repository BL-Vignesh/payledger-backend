package com.bridgelabz.payledger.ledger;

import com.bridgelabz.payledger.ledger.LedgerDtos.JournalEntrySummaryDto;
import com.bridgelabz.payledger.ledger.service.LedgerService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ledger read endpoints consumed by the customer home/activity views and ops console.
 */
@RestController
@RequestMapping("/api/v1/ledger")
public class LedgerController {

    private final LedgerService ledgerService;

    public LedgerController(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @GetMapping("/journals/{journalId}")
    public ResponseEntity<JournalEntrySummaryDto> getJournal(
            @PathVariable String journalId,
            Authentication authentication) {
        return ResponseEntity.ok(ledgerService.getJournal(journalId, authentication));
    }
}
