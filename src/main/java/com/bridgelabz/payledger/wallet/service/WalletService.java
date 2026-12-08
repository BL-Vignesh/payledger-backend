package com.bridgelabz.payledger.wallet.service;

import com.bridgelabz.payledger.wallet.WalletDtos.MerchantPayeeDto;
import com.bridgelabz.payledger.wallet.WalletDtos.PayMerchantResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.PinStatusResponse;
import com.bridgelabz.payledger.wallet.WalletDtos.SetPinRequest;
import com.bridgelabz.payledger.wallet.WalletDtos.TransferRequest;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletSummaryDto;
import com.bridgelabz.payledger.wallet.WalletDtos.WalletTransactionDto;
import org.springframework.security.core.Authentication;

import java.util.List;

/**
 * Service contract for customer wallet summary, transaction history, App PIN, and merchant QR payments.
 */
public interface WalletService {

    WalletSummaryDto getWalletSummary(Authentication authentication);

    List<WalletTransactionDto> getRecentTransactions(Authentication authentication, int limit);

    List<MerchantPayeeDto> getActiveMerchants();

    PayMerchantResponse processTransfer(TransferRequest request, String idempotencyKey, Authentication authentication);

    PinStatusResponse getPinStatus(Authentication authentication);

    PinStatusResponse setAppPin(SetPinRequest request, Authentication authentication);
}
