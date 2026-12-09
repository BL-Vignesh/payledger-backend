package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.config.StatementProperties;
import com.bridgelabz.payledger.dto.CreateStatementRequest;
import com.bridgelabz.payledger.dto.PagedResponse;
import com.bridgelabz.payledger.dto.StatementEntriesPageResponse;
import com.bridgelabz.payledger.dto.StatementRequestResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.StatementRequest;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.StatementRequestRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StatementServiceTest {

    @TempDir
    Path tempDir;

    @Mock
    private WalletAccountService walletAccountService;
    @Mock
    private StatementRequestRepository statementRequestRepository;
    @Mock
    private PostingRepository postingRepository;
    @Mock
    private JournalEntryRepository journalEntryRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private AccountRepository accountRepository;

    private StatementService statementService;
    private CurrentUser currentUser;
    private AppUser appUser;
    private Account wallet;

    @BeforeEach
    void setUp() {
        StatementProperties props = new StatementProperties(tempDir.toString(), 366);
        StatementStorageService storageService = new StatementStorageService(props);
        statementService = new StatementService(
                walletAccountService,
                statementRequestRepository,
                postingRepository,
                journalEntryRepository,
                transferRepository,
                accountRepository,
                storageService,
                props,
                List.of(new CsvStatementRenderer(), new PdfStatementRenderer())
        );

        currentUser = new CurrentUser(
                "sub-1", "customer_test", "customer_test@payledger.local",
                "http://localhost:8180/realms/payledger-customer",
                KeycloakRealm.CUSTOMER, List.of("CUSTOMER"));

        appUser = new AppUser();
        appUser.setId(1L);
        appUser.setName("Customer Test");
        appUser.setStatus("ACTIVE");

        wallet = new Account();
        wallet.setId(8L);
        wallet.setAccountNo("AC10001");
        wallet.setName("Customer Test");
        wallet.setCurrency("INR");
        wallet.setNormalSide("CREDIT");
    }

    @Test
    void getStatementEntriesReturnsPaginatedEntriesAndExactRunningBalances() {
        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(appUser);
        when(walletAccountService.getOrCreateUserWallet(appUser)).thenReturn(wallet);
        when(postingRepository.sumSignedBalanceBefore(eq(8L), any())).thenReturn(10_000L);

        PostingRepository.StatementPeriodAggregate agg = new PostingRepository.StatementPeriodAggregate() {
            @Override
            public Long getTotalCredits() {
                return 50_000L;
            }

            @Override
            public Long getTotalDebits() {
                return 5_000L;
            }

            @Override
            public Long getTotalCount() {
                return 3L;
            }
        };
        when(postingRepository.summarizePeriodActivity(eq(8L), any(), any())).thenReturn(agg);

        JournalEntry je2 = new JournalEntry();
        je2.setId(20L);
        je2.setJournalNo(200020L);
        je2.setType("TOPUP");
        je2.setReferenceId("order_1");
        je2.setMemo("Razorpay top-up");
        je2.setPostedAt(Instant.parse("2026-12-05T10:00:00Z"));

        Posting p2 = Posting.of(20L, 8L, "CREDIT", 50_000L);
        p2.setId(202L);

        when(postingRepository.findStatementPostingsDesc(eq(8L), any(), any(), eq(""), eq(""), any()))
                .thenReturn(new PageImpl<>(List.of(p2), PageRequest.of(0, 1), 3));
        when(journalEntryRepository.findAllById(any())).thenReturn(List.of(je2));
        when(transferRepository.findByJournalIdIn(any())).thenReturn(List.of());
        when(postingRepository.findByJournalIdInOrderByIdAsc(any())).thenReturn(List.of(p2));
        when(accountRepository.findAllById(any())).thenReturn(List.of(wallet));
        when(postingRepository.findRunningBalancesForPostings(8L, List.of(202L)))
                .thenReturn(List.of(new PostingRepository.PostingBalanceProjection() {
                    @Override
                    public Long getPostingId() {
                        return 202L;
                    }

                    @Override
                    public Long getBalanceAfter() {
                        return 60_000L;
                    }
                }));

        StatementEntriesPageResponse result = statementService.getStatementEntries(
                currentUser,
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 9),
                "ALL",
                "ALL",
                0,
                1,
                "DESC"
        );

        assertThat(result.summary().openingBalancePaise()).isEqualTo(10_000L);
        assertThat(result.summary().totalCreditsPaise()).isEqualTo(50_000L);
        assertThat(result.summary().totalDebitsPaise()).isEqualTo(5_000L);
        assertThat(result.summary().closingBalancePaise()).isEqualTo(55_000L);
        assertThat(result.entries().page()).isZero();
        assertThat(result.entries().size()).isEqualTo(1);
        assertThat(result.entries().totalElements()).isEqualTo(3);
        assertThat(result.entries().totalPages()).isEqualTo(3);
        assertThat(result.entries().hasNext()).isTrue();
        assertThat(result.entries().items().get(0).balanceAfterPaise()).isEqualTo(60_000L);
        assertThat(result.entries().items().get(0).counterpartyName()).isEqualTo("Razorpay (Test Mode)");
    }

    @Test
    void generateAndDownloadCsvAndMultiPagePdfAndEnforceOwnership() {
        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(appUser);
        when(walletAccountService.getOrCreateUserWallet(appUser)).thenReturn(wallet);
        when(postingRepository.sumSignedBalanceBefore(eq(8L), any())).thenReturn(0L);
        when(postingRepository.summarizePeriodActivity(eq(8L), any(), any())).thenReturn(null);

        List<Posting> manyPostings = new ArrayList<>();
        List<JournalEntry> manyJournals = new ArrayList<>();
        for (int i = 1; i <= 35; i++) {
            JournalEntry je = new JournalEntry();
            je.setId((long) i);
            je.setJournalNo(200000L + i);
            je.setType("TOPUP");
            je.setReferenceId("ord_" + i);
            je.setMemo(i == 1 ? "=FORMULA_TEST" : "Topup #" + i);
            je.setPostedAt(Instant.parse("2026-12-01T10:00:00Z").plusSeconds(i * 60L));
            manyJournals.add(je);

            Posting p = Posting.of((long) i, 8L, "CREDIT", 10_000L);
            p.setId(1000L + i);
            manyPostings.add(p);
        }

        when(postingRepository.findAllStatementPostingsAsc(eq(8L), any(), any())).thenReturn(manyPostings);
        when(journalEntryRepository.findAllById(any())).thenReturn(manyJournals);
        when(transferRepository.findByJournalIdIn(any())).thenReturn(List.of());
        when(postingRepository.findByJournalIdInOrderByIdAsc(any())).thenReturn(manyPostings);
        when(accountRepository.findAllById(any())).thenReturn(List.of(wallet));

        when(statementRequestRepository.saveAndFlush(any(StatementRequest.class))).thenAnswer(inv -> {
            StatementRequest req = inv.getArgument(0);
            if (req.getId() == null) {
                req.setId("CSV".equals(req.getFormat()) ? 11L : 12L);
            }
            return req;
        });

        StatementRequestResponse csvMeta = statementService.createStatement(
                currentUser,
                new CreateStatementRequest(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 9), "CSV")
        );
        assertThat(csvMeta.status()).isEqualTo("READY");
        assertThat(csvMeta.checksumSha256()).hasSize(64);
        assertThat(csvMeta.downloadUrl()).isEqualTo("/api/v1/statements/11/download");

        StatementRequest storedCsv = StatementRequest.initiate(
                1L, 8L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 9), "CSV");
        storedCsv.setId(11L);
        storedCsv.markReady("stmt-11.csv", csvMeta.checksumSha256());
        when(statementRequestRepository.findById(11L)).thenReturn(Optional.of(storedCsv));

        StatementService.DownloadedStatement csvDownload = statementService.downloadStatement(currentUser, 11L);
        String csvText = new String(csvDownload.content(), StandardCharsets.UTF_8);
        assertThat(csvText).contains("PayLedger Account Statement", "AC10001", "JE-200001", "'=FORMULA_TEST");

        StatementRequestResponse pdfMeta = statementService.createStatement(
                currentUser,
                new CreateStatementRequest(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 9), "PDF")
        );
        StatementRequest storedPdf = StatementRequest.initiate(
                1L, 8L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 9), "PDF");
        storedPdf.setId(12L);
        storedPdf.markReady("stmt-12.pdf", pdfMeta.checksumSha256());
        when(statementRequestRepository.findById(12L)).thenReturn(Optional.of(storedPdf));

        StatementService.DownloadedStatement pdfDownload = statementService.downloadStatement(currentUser, 12L);
        String pdfText = new String(pdfDownload.content(), StandardCharsets.ISO_8859_1);
        assertThat(pdfText).startsWith("%PDF-1.4");
        assertThat(pdfText).contains("Page 1 of 2", "Page 2 of 2", "%%EOF");

        StatementRequest someoneElses = StatementRequest.initiate(
                99L, 88L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 9), "PDF");
        someoneElses.setId(99L);
        when(statementRequestRepository.findById(99L)).thenReturn(Optional.of(someoneElses));

        assertThatThrownBy(() -> statementService.downloadStatement(currentUser, 99L))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> statementService.createStatement(
                currentUser,
                new CreateStatementRequest(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1), "PDF")
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void listStatementRequestsReturnsPagedHistory() {
        when(walletAccountService.resolveAppUser(currentUser)).thenReturn(appUser);
        when(walletAccountService.getOrCreateUserWallet(appUser)).thenReturn(wallet);

        StatementRequest item = StatementRequest.initiate(
                1L, 8L, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 9), "PDF");
        item.setId(5L);
        item.markReady("stmt-5.pdf", "a".repeat(64));

        when(statementRequestRepository.findByUserIdOrderByRequestedAtDescIdDesc(eq(1L), any()))
                .thenReturn(new PageImpl<>(List.of(item), PageRequest.of(0, 10), 1));

        PagedResponse<StatementRequestResponse> page = statementService.listStatementRequests(currentUser, 0, 10);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items().get(0).format()).isEqualTo("PDF");
        assertThat(page.items().get(0).accountNo()).isEqualTo("AC10001");
    }
}
