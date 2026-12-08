package com.bridgelabz.payledger.wallet;

import com.bridgelabz.payledger.wallet.WalletDtos.MerchantPayeeDto;
import com.bridgelabz.payledger.wallet.WalletDtos.PayMerchantResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.TransferRequest;
import com.bridgelabz.payledger.wallet.service.WalletService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Merchant directory and transfer endpoints implemented in the wallet module.
 */
@RestController
@RequestMapping("/api/v1")
public class WalletMerchantController {

    private final WalletService walletService;

    public WalletMerchantController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping("/merchants")
    public ResponseEntity<List<MerchantPayeeDto>> listMerchants() {
        return ResponseEntity.ok(walletService.getActiveMerchants());
    }

    @PostMapping("/transfers")
    public ResponseEntity<PayMerchantResponse> createTransfer(
            @Valid @RequestBody TransferRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        return ResponseEntity.ok(walletService.processTransfer(request, idempotencyKey, authentication));
    }
}
