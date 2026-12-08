package com.bridgelabz.payledger.wallet;

import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.CreateOrderResponse;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupRequest;
import com.bridgelabz.payledger.payment.PaymentDtos.TopupResponse;
import com.bridgelabz.payledger.payment.service.PaymentService;
import com.bridgelabz.payledger.wallet.WalletDtos.PinStatusResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.SetPinRequest;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import com.bridgelabz.payledger.wallet.service.WalletService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Wallet endpoints consumed by the customer home page ({@code WalletPage}).
 */
@RestController
@RequestMapping("/api/v1/wallet")
public class WalletController {

    private final WalletService walletService;
    private final PaymentService paymentService;

    public WalletController(WalletService walletService, PaymentService paymentService) {
        this.walletService = walletService;
        this.paymentService = paymentService;
    }

    @GetMapping
    public ResponseEntity<WalletSummaryDto> getWallet(Authentication authentication) {
        return ResponseEntity.ok(walletService.getWalletSummary(authentication));
    }

    @GetMapping("/transactions")
    public ResponseEntity<List<WalletTransactionDto>> getTransactions(
            Authentication authentication,
            @RequestParam(defaultValue = "7") int limit) {
        return ResponseEntity.ok(walletService.getRecentTransactions(authentication, limit));
    }

    @PostMapping("/topup/order")
    public ResponseEntity<CreateOrderResponse> createTopupOrder(
            @Valid @RequestBody CreateOrderRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(paymentService.createTopupOrder(request, authentication));
    }

    @PostMapping("/topup")
    public ResponseEntity<TopupResponse> topup(
            @Valid @RequestBody TopupRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(paymentService.topupWallet(request, authentication));
    }

    @GetMapping("/pin")
    public ResponseEntity<PinStatusResponse> getPinStatus(Authentication authentication) {
        return ResponseEntity.ok(walletService.getPinStatus(authentication));
    }

    @PostMapping("/pin")
    public ResponseEntity<PinStatusResponse> setAppPin(
            @Valid @RequestBody SetPinRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(walletService.setAppPin(request, authentication));
    }
}
