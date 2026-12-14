package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.AdminTransactionResponse;
import com.bridgelabz.payledger.service.AdminTransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@Tag(
        name = "Admin Transactions",
        description = "Administrative transaction listing endpoints (requires PLATFORM_ADMIN)"
)
@SecurityRequirement(name = "bearerAuth")
public class AdminTransactionController {

    private final AdminTransactionService adminTransactionService;

    public AdminTransactionController(AdminTransactionService adminTransactionService) {
        this.adminTransactionService = adminTransactionService;
    }

    @Operation(
            summary = "Get all transactions",
            description = "Returns P2P transfers, merchant payments, and wallet top-ups."
    )
    @GetMapping("/transactions")
    public ResponseEntity<List<AdminTransactionResponse>> getAllTransactions() {
        return ResponseEntity.ok(adminTransactionService.getAllTransactions());
    }
}