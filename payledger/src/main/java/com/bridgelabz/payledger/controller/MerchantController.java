package com.bridgelabz.payledger.controller;

import com.bridgelabz.payledger.dto.MerchantResponse;
import com.bridgelabz.payledger.service.MerchantDirectoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Active merchant QR payee directory endpoints.
 */
@RestController
@RequestMapping("/api/v1/merchants")
@Tag(name = "Merchants", description = "Active PayLedger merchant QR payee directory")
@SecurityRequirement(name = "bearerAuth")
public class MerchantController {

    private final MerchantDirectoryService merchantDirectoryService;

    public MerchantController(MerchantDirectoryService merchantDirectoryService) {
        this.merchantDirectoryService = merchantDirectoryService;
    }

    @Operation(summary = "List active merchants", description = "Returns active PayLedger merchants with their active QR payloads and MDR rates.")
    @GetMapping
    public ResponseEntity<List<MerchantResponse>> listMerchants() {
        return ResponseEntity.ok(merchantDirectoryService.getActiveMerchants());
    }
}
