package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.dto.MerchantResponse;
import com.bridgelabz.payledger.dto.SendMoneyRequest;
import com.bridgelabz.payledger.dto.SendMoneyResponse;
import com.bridgelabz.payledger.dto.WalletSummaryResponse;
import com.bridgelabz.payledger.dto.WalletTransactionResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.Hold;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.Merchant;
import com.bridgelabz.payledger.entity.MerchantQr;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.SagaStepLog;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.repository.HoldRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.MerchantQrRepository;
import com.bridgelabz.payledger.repository.MerchantRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.SagaStepLogRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MerchantAndLedgerServiceTest {

    @Mock
    private MerchantRepository merchantRepository;
    @Mock
    private MerchantQrRepository merchantQrRepository;
    @Mock
    private AccountRepository accountRepository;
    @Mock
    private AppUserRepository appUserRepository;
    @Mock
    private WalletAccountService walletAccountService;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private HoldRepository holdRepository;
    @Mock
    private SagaStepLogRepository sagaStepLogRepository;
    @Mock
    private JournalEntryRepository journalEntryRepository;
    @Mock
    private PostingRepository postingRepository;

    private MerchantDirectoryService merchantDirectoryService;
    private MerchantTransferProcessor merchantTransferProcessor;
    private LedgerQueryService ledgerQueryService;

    @BeforeEach
    void setUp() {
        merchantDirectoryService = new MerchantDirectoryService(
                merchantRepository, merchantQrRepository, accountRepository, appUserRepository, walletAccountService);
        TransferSagaExecutor sagaExecutor = new TransferSagaExecutor(
                walletAccountService, transferRepository, holdRepository, sagaStepLogRepository,
                journalEntryRepository, postingRepository, accountRepository);
        merchantTransferProcessor = new MerchantTransferProcessor(
                walletAccountService, merchantDirectoryService, sagaExecutor, accountRepository);
        ledgerQueryService = new LedgerQueryService(
                journalEntryRepository, postingRepository, accountRepository, merchantRepository, walletAccountService);
    }

    @Test
    void listActiveMerchantsBatchLoadsQrAndSettlementAccounts() {
        Merchant merchant = Merchant.active(3L, "Merchant Test", "Retail", 150);
        merchant.setId(1L);
        MerchantQr qr = MerchantQr.activeFor(1L, "pl://pay/M1001");
        Account acct = new Account();
        acct.setId(18L);
        acct.setOwnerId(1L);
        acct.setAccountNo("MC10001");
        acct.setStatus("ACTIVE");

        when(merchantRepository.findByStatusOrderByIdAsc("ACTIVE")).thenReturn(List.of(merchant));
        when(merchantQrRepository.findByMerchantIdInAndActiveTrue(List.of(1L))).thenReturn(List.of(qr));
        when(accountRepository.findByOwnerTypeAndOwnerIdInAndType("MERCHANT", List.of(1L), "MERCHANT"))
                .thenReturn(List.of(acct));

        List<MerchantResponse> result = merchantDirectoryService.getActiveMerchants();
        assertThat(result).hasSize(1);
        assertThat(result.get(0).walletId()).isEqualTo("MC10001");
        assertThat(result.get(0).mdrBps()).isEqualTo(150);
        assertThat(result.get(0).qrPayload()).isEqualTo("pl://pay/M1001");
    }

    @Test
    void merchantTransferSplitsMdrFeeIntoBalancedThreePostingJournal() {
        AppUser sender = new AppUser();
        sender.setId(1L);
        sender.setName("Customer Test");
        sender.setStatus("ACTIVE");

        Account senderWallet = new Account();
        senderWallet.setId(8L);
        senderWallet.setAccountNo("AC10001");
        senderWallet.setName("Customer Test");
        senderWallet.setType("USER_WALLET");
        senderWallet.setStatus("ACTIVE");

        Merchant merchant = Merchant.active(3L, "Merchant Test", "Retail", 150);
        merchant.setId(1L);
        Account merchantAccount = new Account();
        merchantAccount.setId(18L);
        merchantAccount.setAccountNo("MC10001");
        merchantAccount.setName("Merchant Test");
        merchantAccount.setType("MERCHANT");
        merchantAccount.setStatus("ACTIVE");

        Account feeAccount = new Account();
        feeAccount.setId(4L);
        feeAccount.setAccountNo("PLT-4100");
        feeAccount.setName("MDR fee income");
        feeAccount.setType("FEE_INCOME");
        feeAccount.setStatus("ACTIVE");

        WalletSummaryResponse summary = new WalletSummaryResponse(
                "AC10001", "2100", "Customer Test", "98•••••210", "INR", "FULL", "Full KYC",
                "ACTIVE", "APPROVED", 500_000L, 500_000L, 0L,
                new WalletSummaryResponse.WalletLimitsResponse(
                        20_000_000L, 20_000_000L, 0L, 5_000_000L, 0L, 20, 0L, true),
                Instant.now()
        );

        when(merchantRepository.findByIdAndStatus(1L, "ACTIVE")).thenReturn(Optional.of(merchant));
        when(walletAccountService.getOrCreateMerchantAccount(merchant)).thenReturn(merchantAccount);
        when(transferRepository.findByIdempotencyKey(any())).thenReturn(Optional.empty());
        when(walletAccountService.buildWalletSummary(sender, senderWallet)).thenReturn(summary);
        when(accountRepository.findByAccountNo("PLT-4100")).thenReturn(Optional.of(feeAccount));
        when(transferRepository.saveAndFlush(any(Transfer.class))).thenAnswer(inv -> {
            Transfer t = inv.getArgument(0);
            if (t.getId() == null) {
                t.setId(99L);
                t.setTransferNo(90000099L);
            }
            return t;
        });
        when(holdRepository.saveAndFlush(any(Hold.class))).thenAnswer(inv -> {
            Hold h = inv.getArgument(0);
            if (h.getId() == null) {
                h.setId(77L);
            }
            return h;
        });
        when(sagaStepLogRepository.saveAndFlush(any(SagaStepLog.class))).thenAnswer(inv -> inv.getArgument(0));
        when(journalEntryRepository.saveAndFlush(any(JournalEntry.class))).thenAnswer(inv -> {
            JournalEntry je = inv.getArgument(0);
            je.setId(300L);
            je.setJournalNo(200300L);
            return je;
        });
        when(journalEntryRepository.findById(300L)).thenAnswer(inv -> {
            JournalEntry je = new JournalEntry();
            je.setId(300L);
            je.setJournalNo(200300L);
            je.setType("MERCHANT_PAYMENT");
            je.setReferenceId("99");
            je.setPostedAt(Instant.now());
            return Optional.of(je);
        });
        when(postingRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> inv.getArgument(0));

        SendMoneyResponse response = merchantTransferProcessor.process(
                sender,
                senderWallet,
                UUID.randomUUID(),
                new SendMoneyRequest("1", null, 10_000L, "Coffee", "MERCHANT", null)
        );

        assertThat(response.transaction().type()).isEqualTo("MERCHANT");
        assertThat(response.transaction().feePaise()).isEqualTo(150L);
        assertThat(response.transaction().journalId()).isEqualTo("JE-200300");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Posting>> postingsCaptor = ArgumentCaptor.forClass(List.class);
        verify(postingRepository).saveAllAndFlush(postingsCaptor.capture());
        List<Posting> savedPostings = postingsCaptor.getValue();
        assertThat(savedPostings).hasSize(3);
        assertThat(savedPostings.get(0).getAmount()).isEqualTo(10_000L);
        assertThat(savedPostings.get(1).getAmount()).isEqualTo(9_850L);
        assertThat(savedPostings.get(2).getAmount()).isEqualTo(150L);
    }

    @Test
    void ledgerQueryEnforcesCustomerParticipantAuthorization() {
        CurrentUser otherCustomer = new CurrentUser(
                "sub-99", "other", "other@payledger.local",
                "http://localhost:8180/realms/payledger-customer",
                KeycloakRealm.CUSTOMER, List.of("CUSTOMER"));
        AppUser user = new AppUser();
        user.setId(99L);
        user.setRole("CUSTOMER");

        Account ownWallet = new Account();
        ownWallet.setId(999L);

        JournalEntry journal = new JournalEntry();
        journal.setId(10L);
        journal.setJournalNo(200010L);
        journal.setType("P2P_TRANSFER");
        journal.setReferenceId("1");
        journal.setPostedAt(Instant.now());

        Posting posting = Posting.of(10L, 8L, "DEBIT", 5000L);

        when(journalEntryRepository.findByJournalNo(200010L)).thenReturn(Optional.of(journal));
        when(postingRepository.findByJournalIdOrderByIdAsc(10L)).thenReturn(List.of(posting));
        when(walletAccountService.resolveAppUser(otherCustomer)).thenReturn(user);
        when(accountRepository.findByOwnerTypeAndOwnerIdAndType("USER", 99L, "USER_WALLET"))
                .thenReturn(Optional.of(ownWallet));

        assertThatThrownBy(() -> ledgerQueryService.getJournal("JE-200010", otherCustomer))
                .isInstanceOf(AccessDeniedException.class);
    }
}
