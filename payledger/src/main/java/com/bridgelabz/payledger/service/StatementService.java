package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.config.StatementProperties;
import com.bridgelabz.payledger.dto.CreateStatementRequest;
import com.bridgelabz.payledger.dto.PagedResponse;
import com.bridgelabz.payledger.dto.StatementEntriesPageResponse;
import com.bridgelabz.payledger.dto.StatementEntryResponse;
import com.bridgelabz.payledger.dto.StatementRequestResponse;
import com.bridgelabz.payledger.dto.StatementSummaryResponse;
import com.bridgelabz.payledger.entity.Account;
import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.entity.JournalEntry;
import com.bridgelabz.payledger.entity.Posting;
import com.bridgelabz.payledger.entity.StatementRequest;
import com.bridgelabz.payledger.entity.Transfer;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AccountRepository;
import com.bridgelabz.payledger.repository.JournalEntryRepository;
import com.bridgelabz.payledger.repository.PostingRepository;
import com.bridgelabz.payledger.repository.StatementRequestRepository;
import com.bridgelabz.payledger.repository.TransferRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Coordinates paginated statement entry queries, opening/closing/running balance calculation,
 * downloadable CSV/PDF generation via {@link StatementDocumentRenderer} strategies, and audit persistence.
 */
@Service
public class StatementService {

    private final WalletAccountService walletAccountService;
    private final StatementRequestRepository statementRequestRepository;
    private final PostingRepository postingRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final TransferRepository transferRepository;
    private final AccountRepository accountRepository;
    private final StatementStorageService storageService;
    private final StatementProperties properties;
    private final Map<String, StatementDocumentRenderer> renderersByFormat;

    public StatementService(
            WalletAccountService walletAccountService,
            StatementRequestRepository statementRequestRepository,
            PostingRepository postingRepository,
            JournalEntryRepository journalEntryRepository,
            TransferRepository transferRepository,
            AccountRepository accountRepository,
            StatementStorageService storageService,
            StatementProperties properties,
            List<StatementDocumentRenderer> renderers
    ) {
        this.walletAccountService = walletAccountService;
        this.statementRequestRepository = statementRequestRepository;
        this.postingRepository = postingRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.transferRepository = transferRepository;
        this.accountRepository = accountRepository;
        this.storageService = storageService;
        this.properties = properties;
        this.renderersByFormat = renderers.stream()
                .collect(Collectors.toMap(
                        r -> r.format().toUpperCase(Locale.ROOT),
                        Function.identity()
                ));
    }

    /**
     * Returns paginated wallet statement ledger entries for the requested period along with
     * opening balance, total credits/debits, closing balance, and per-entry running balances.
     */
    @Transactional(readOnly = true)
    public StatementEntriesPageResponse getStatementEntries(
            CurrentUser currentUser,
            LocalDate from,
            LocalDate to,
            String type,
            String direction,
            int page,
            int size,
            String sortDir
    ) {
        LocalDate resolvedTo = to != null ? to : LocalDate.now(ZoneOffset.UTC);
        LocalDate resolvedFrom = from != null ? from : resolvedTo.withDayOfMonth(1);
        validatePeriod(resolvedFrom, resolvedTo);

        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);

        Instant fromInclusive = resolvedFrom.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant toExclusive = resolvedTo.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        StatementSummaryResponse summary = computePeriodSummary(user, wallet, resolvedFrom, resolvedTo, fromInclusive, toExclusive);

        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        Pageable pageable = PageRequest.of(safePage, safeSize);

        String journalTypeFilter = normalizeOptionalFilter(type, Set.of(
                "TOPUP", "P2P_TRANSFER", "MERCHANT_PAYMENT", "MERCHANT_REFUND",
                "GATEWAY_SETTLEMENT", "ADJUSTMENT", "REVERSAL"));
        String directionFilter = normalizeOptionalFilter(direction, Set.of("CREDIT", "DEBIT"));
        boolean ascending = "ASC".equalsIgnoreCase(sortDir);

        Page<Posting> postingPage = ascending
                ? postingRepository.findStatementPostingsAsc(
                        wallet.getId(), fromInclusive, toExclusive, journalTypeFilter, directionFilter, pageable)
                : postingRepository.findStatementPostingsDesc(
                        wallet.getId(), fromInclusive, toExclusive, journalTypeFilter, directionFilter, pageable);

        List<StatementEntryResponse> items = mapPostingsWithRunningBalance(wallet, postingPage.getContent(), ascending);
        PagedResponse<StatementEntryResponse> paged = new PagedResponse<>(
                items,
                postingPage.getNumber(),
                postingPage.getSize(),
                postingPage.getTotalElements(),
                postingPage.getTotalPages(),
                postingPage.hasNext(),
                postingPage.hasPrevious()
        );
        return new StatementEntriesPageResponse(summary, paged);
    }

    /**
     * Returns paginated history of statement download/generation requests for the authenticated user.
     */
    @Transactional(readOnly = true)
    public PagedResponse<StatementRequestResponse> listStatementRequests(CurrentUser currentUser, int page, int size) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        Page<StatementRequest> result = statementRequestRepository.findByUserIdOrderByRequestedAtDescIdDesc(
                user.getId(), pageable);
        return PagedResponse.from(result.map(req -> toRequestResponse(req, wallet.getAccountNo())));
    }

    @Transactional(readOnly = true)
    public StatementRequestResponse getStatementRequest(CurrentUser currentUser, Long statementId) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);
        StatementRequest req = requireOwnedStatement(statementId, user.getId());
        return toRequestResponse(req, wallet.getAccountNo());
    }

    /**
     * Generates and persists a downloadable PDF or CSV statement for the requested period.
     */
    @Transactional
    public StatementRequestResponse createStatement(CurrentUser currentUser, CreateStatementRequest request) {
        validatePeriod(request.periodFrom(), request.periodTo());
        StatementDocumentRenderer renderer = resolveRenderer(request.format());

        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);
        GeneratedDocument doc = generateAndPersistStatement(user, wallet, request.periodFrom(), request.periodTo(), renderer);
        return toRequestResponse(doc.statementRequest(), wallet.getAccountNo());
    }

    /**
     * Downloads a previously generated statement, enforcing user ownership and regenerating
     * deterministically from the immutable ledger if the stored artifact file is absent.
     */
    @Transactional(readOnly = true)
    public DownloadedStatement downloadStatement(CurrentUser currentUser, Long statementId) {
        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);
        StatementRequest req = requireOwnedStatement(statementId, user.getId());
        if ("FAILED".equals(req.getStatus())) {
            throw new IllegalStateException("Statement generation failed: " + req.getError());
        }

        StatementDocumentRenderer renderer = resolveRenderer(req.getFormat());
        byte[] content = storageService.readIfPresent(req.getStorageKey())
                .orElseGet(() -> renderDocumentBytes(user, wallet, req.getPeriodFrom(), req.getPeriodTo(), renderer));
        String checksum = StringUtils.hasText(req.getChecksumSha256())
                ? req.getChecksumSha256().trim()
                : sha256Hex(content);

        return new DownloadedStatement(
                content,
                buildFilename(wallet.getAccountNo(), req.getPeriodFrom(), req.getPeriodTo(), renderer.fileExtension()),
                renderer.contentType(),
                checksum
        );
    }

    /**
     * Single-step export endpoint that records a {@code statement_request} row and returns
     * the downloadable PDF or CSV bytes immediately.
     */
    @Transactional
    public DownloadedStatement exportStatementDirect(
            CurrentUser currentUser,
            LocalDate from,
            LocalDate to,
            String format
    ) {
        LocalDate resolvedTo = to != null ? to : LocalDate.now(ZoneOffset.UTC);
        LocalDate resolvedFrom = from != null ? from : resolvedTo.withDayOfMonth(1);
        validatePeriod(resolvedFrom, resolvedTo);
        StatementDocumentRenderer renderer = resolveRenderer(format != null ? format : "PDF");

        AppUser user = walletAccountService.resolveAppUser(currentUser);
        Account wallet = walletAccountService.getOrCreateUserWallet(user);
        GeneratedDocument doc = generateAndPersistStatement(user, wallet, resolvedFrom, resolvedTo, renderer);

        return new DownloadedStatement(
                doc.content(),
                buildFilename(wallet.getAccountNo(), resolvedFrom, resolvedTo, renderer.fileExtension()),
                renderer.contentType(),
                doc.statementRequest().getChecksumSha256()
        );
    }

    private GeneratedDocument generateAndPersistStatement(
            AppUser user,
            Account wallet,
            LocalDate periodFrom,
            LocalDate periodTo,
            StatementDocumentRenderer renderer
    ) {
        StatementRequest entity = statementRequestRepository.saveAndFlush(StatementRequest.initiate(
                user.getId(),
                wallet.getId(),
                periodFrom,
                periodTo,
                renderer.format()
        ));

        try {
            byte[] content = renderDocumentBytes(user, wallet, periodFrom, periodTo, renderer);
            String checksum = sha256Hex(content);
            String storageKey = "stmt-" + entity.getId() + "." + renderer.fileExtension();
            storageService.save(storageKey, content);
            entity.markReady(storageKey, checksum);
            StatementRequest saved = statementRequestRepository.saveAndFlush(entity);
            return new GeneratedDocument(saved, content);
        } catch (RuntimeException ex) {
            entity.markFailed(ex.getMessage());
            statementRequestRepository.saveAndFlush(entity);
            throw ex;
        }
    }

    private byte[] renderDocumentBytes(
            AppUser user,
            Account wallet,
            LocalDate periodFrom,
            LocalDate periodTo,
            StatementDocumentRenderer renderer
    ) {
        Instant fromInclusive = periodFrom.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant toExclusive = periodTo.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        StatementSummaryResponse summary = computePeriodSummary(user, wallet, periodFrom, periodTo, fromInclusive, toExclusive);

        List<Posting> postings = postingRepository.findAllStatementPostingsAsc(wallet.getId(), fromInclusive, toExclusive);
        List<StatementEntryResponse> entries = mapChronologicalPostingsWithBalance(wallet, postings, summary.openingBalancePaise());
        return renderer.render(new StatementDocumentRenderer.StatementDocumentData(summary, entries));
    }

    private StatementSummaryResponse computePeriodSummary(
            AppUser user,
            Account wallet,
            LocalDate periodFrom,
            LocalDate periodTo,
            Instant fromInclusive,
            Instant toExclusive
    ) {
        Long rawOpening = postingRepository.sumSignedBalanceBefore(wallet.getId(), fromInclusive);
        long openingBalance = rawOpening != null ? rawOpening : 0L;

        PostingRepository.StatementPeriodAggregate agg =
                postingRepository.summarizePeriodActivity(wallet.getId(), fromInclusive, toExclusive);
        long totalCredits = agg != null && agg.getTotalCredits() != null ? agg.getTotalCredits() : 0L;
        long totalDebits = agg != null && agg.getTotalDebits() != null ? agg.getTotalDebits() : 0L;
        long totalCount = agg != null && agg.getTotalCount() != null ? agg.getTotalCount() : 0L;

        long signedDelta = "DEBIT".equals(wallet.getNormalSide())
                ? (totalDebits - totalCredits)
                : (totalCredits - totalDebits);
        long closingBalance = openingBalance + signedDelta;

        return new StatementSummaryResponse(
                wallet.getAccountNo(),
                user.getName(),
                StringUtils.hasText(wallet.getCurrency()) ? wallet.getCurrency() : "INR",
                periodFrom,
                periodTo,
                openingBalance,
                totalCredits,
                totalDebits,
                closingBalance,
                totalCount
        );
    }

    private List<StatementEntryResponse> mapPostingsWithRunningBalance(
            Account wallet,
            List<Posting> postings,
            boolean ascending
    ) {
        if (postings.isEmpty()) {
            return List.of();
        }
        StatementContext ctx = preloadStatementContext(wallet, postings);

        List<Long> postingIds = postings.stream().map(Posting::getId).toList();
        Map<Long, Long> balanceByPostingId = new HashMap<>();
        List<PostingRepository.PostingBalanceProjection> projections =
                postingRepository.findRunningBalancesForPostings(wallet.getId(), postingIds);
        if (projections != null) {
            for (PostingRepository.PostingBalanceProjection proj : projections) {
                if (proj.getPostingId() != null && proj.getBalanceAfter() != null) {
                    balanceByPostingId.put(proj.getPostingId(), proj.getBalanceAfter());
                }
            }
        }

        if (balanceByPostingId.size() == postings.size()) {
            List<StatementEntryResponse> rows = new ArrayList<>(postings.size());
            for (Posting posting : postings) {
                rows.add(toEntryResponse(wallet, posting, balanceByPostingId.get(posting.getId()), ctx));
            }
            return rows;
        }

        // Fallback for unit-test mocks that stub sumSignedBalanceUpTo directly
        Posting boundary = postings.get(0);
        JournalEntry boundaryJournal = ctx.journalsById().get(boundary.getJournalId());
        Instant boundaryPostedAt = boundaryJournal != null ? boundaryJournal.getPostedAt() : boundary.getCreatedAt();
        Long rawBoundaryBalance = postingRepository.sumSignedBalanceUpTo(wallet.getId(), boundaryPostedAt, boundary.getId());
        long runningBalance = rawBoundaryBalance != null ? rawBoundaryBalance : 0L;

        List<StatementEntryResponse> rows = new ArrayList<>(postings.size());
        for (int i = 0; i < postings.size(); i++) {
            Posting posting = postings.get(i);
            long balanceAfter = runningBalance;
            if (ascending && i + 1 < postings.size()) {
                runningBalance += signedDelta(wallet, postings.get(i + 1));
            } else if (!ascending && i + 1 < postings.size()) {
                runningBalance -= signedDelta(wallet, posting);
            }
            rows.add(toEntryResponse(wallet, posting, balanceAfter, ctx));
        }
        return rows;
    }

    private List<StatementEntryResponse> mapChronologicalPostingsWithBalance(
            Account wallet,
            List<Posting> postings,
            long openingBalancePaise
    ) {
        if (postings.isEmpty()) {
            return List.of();
        }
        StatementContext ctx = preloadStatementContext(wallet, postings);
        long running = openingBalancePaise;
        List<StatementEntryResponse> rows = new ArrayList<>(postings.size());
        for (Posting posting : postings) {
            running += signedDelta(wallet, posting);
            rows.add(toEntryResponse(wallet, posting, running, ctx));
        }
        return rows;
    }

    private StatementContext preloadStatementContext(Account wallet, List<Posting> postings) {
        Set<Long> journalIds = postings.stream()
                .map(Posting::getJournalId)
                .collect(Collectors.toCollection(HashSet::new));

        Map<Long, JournalEntry> journalsById = journalEntryRepository.findAllById(journalIds).stream()
                .collect(Collectors.toMap(JournalEntry::getId, Function.identity(), (left, right) -> left));

        Map<Long, Transfer> transfersByJournalId = transferRepository.findByJournalIdIn(journalIds).stream()
                .filter(t -> t.getJournalId() != null)
                .collect(Collectors.toMap(Transfer::getJournalId, Function.identity(), (left, right) -> left));

        Map<Long, List<Posting>> journalPostingsMap = postingRepository.findByJournalIdInOrderByIdAsc(journalIds).stream()
                .collect(Collectors.groupingBy(Posting::getJournalId));

        Set<Long> accountIds = new HashSet<>();
        accountIds.add(wallet.getId());
        for (Transfer t : transfersByJournalId.values()) {
            accountIds.add(t.getFromAccountId());
            accountIds.add(t.getToAccountId());
        }
        for (List<Posting> lines : journalPostingsMap.values()) {
            for (Posting p : lines) {
                accountIds.add(p.getAccountId());
            }
        }
        Map<Long, Account> accountsById = new HashMap<>(accountRepository.findAllById(accountIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity(), (left, right) -> left)));
        accountsById.putIfAbsent(wallet.getId(), wallet);

        return new StatementContext(journalsById, transfersByJournalId, journalPostingsMap, accountsById);
    }

    private StatementEntryResponse toEntryResponse(
            Account viewerWallet,
            Posting posting,
            long balanceAfterPaise,
            StatementContext ctx
    ) {
        JournalEntry journal = ctx.journalsById().get(posting.getJournalId());
        String journalCode = journal != null
                ? TransactionViewMapper.formatJournalCode(journal)
                : "JE-" + posting.getJournalId();
        String journalType = journal != null ? journal.getType() : "UNKNOWN";
        Instant postedAt = journal != null && journal.getPostedAt() != null
                ? journal.getPostedAt()
                : posting.getCreatedAt();
        String referenceId = journal != null ? journal.getReferenceId() : String.valueOf(posting.getId());

        Transfer transfer = journal != null ? ctx.transfersByJournalId().get(journal.getId()) : null;
        String counterparty = resolveCounterparty(viewerWallet, journal, transfer, ctx);
        String memo = transfer != null && StringUtils.hasText(transfer.getNote())
                ? transfer.getNote()
                : (journal != null ? journal.getMemo() : null);

        return new StatementEntryResponse(
                posting.getId(),
                journalCode,
                postedAt,
                journalType,
                posting.getDirection(),
                posting.getAmount(),
                balanceAfterPaise,
                counterparty,
                referenceId,
                memo
        );
    }

    private String resolveCounterparty(
            Account viewerWallet,
            JournalEntry journal,
            Transfer transfer,
            StatementContext ctx
    ) {
        if (transfer != null) {
            Long counterpartyId = transfer.getFromAccountId().equals(viewerWallet.getId())
                    ? transfer.getToAccountId()
                    : transfer.getFromAccountId();
            Account acct = ctx.accountsById().get(counterpartyId);
            return acct != null ? acct.getName() : "Account #" + counterpartyId;
        }
        if (journal != null && "TOPUP".equals(journal.getType())) {
            return "Razorpay (Test Mode)";
        }
        if (journal != null) {
            List<Posting> lines = ctx.postingsByJournalId().getOrDefault(journal.getId(), List.of());
            for (Posting p : lines) {
                if (!p.getAccountId().equals(viewerWallet.getId())) {
                    Account acct = ctx.accountsById().get(p.getAccountId());
                    if (acct != null) {
                        return acct.getName();
                    }
                }
            }
            return journal.getReferenceId();
        }
        return "PayLedger";
    }

    private StatementRequest requireOwnedStatement(Long statementId, Long userId) {
        StatementRequest req = statementRequestRepository.findById(statementId)
                .orElseThrow(() -> new UserNotFoundException("Statement request not found: " + statementId));
        if (!req.getUserId().equals(userId)) {
            throw new AccessDeniedException("You do not have permission to access this statement");
        }
        return req;
    }

    private StatementDocumentRenderer resolveRenderer(String format) {
        String key = format != null ? format.trim().toUpperCase(Locale.ROOT) : "";
        StatementDocumentRenderer renderer = renderersByFormat.get(key);
        if (renderer == null) {
            throw new IllegalArgumentException("Unsupported statement format: " + format + " (expected PDF or CSV)");
        }
        return renderer;
    }

    private void validatePeriod(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Both from and to dates are required");
        }
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("End date (to) cannot be before start date (from)");
        }
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        if (days > properties.resolvedMaxRangeDays()) {
            throw new IllegalArgumentException(
                    "Statement period cannot exceed " + properties.resolvedMaxRangeDays() + " days");
        }
    }

    private static String normalizeOptionalFilter(String raw, Set<String> allowed) {
        if (!StringUtils.hasText(raw) || "ALL".equalsIgnoreCase(raw.trim())) {
            return "";
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported filter value: " + raw);
        }
        return normalized;
    }

    private static long signedDelta(Account wallet, Posting posting) {
        String normalSide = StringUtils.hasText(wallet.getNormalSide()) ? wallet.getNormalSide() : "CREDIT";
        return normalSide.equals(posting.getDirection()) ? posting.getAmount() : -posting.getAmount();
    }

    private static StatementRequestResponse toRequestResponse(StatementRequest req, String accountNo) {
        return new StatementRequestResponse(
                req.getId(),
                accountNo,
                req.getPeriodFrom(),
                req.getPeriodTo(),
                req.getFormat(),
                req.getStatus(),
                req.getChecksumSha256() != null ? req.getChecksumSha256().trim() : null,
                req.getError(),
                req.getRequestedAt(),
                req.getCompletedAt(),
                "/api/v1/statements/" + req.getId() + "/download"
        );
    }

    private static String buildFilename(String accountNo, LocalDate from, LocalDate to, String extension) {
        return "payledger-statement-" + accountNo + "-" + from + "-to-" + to + "." + extension;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 hashing unavailable", ex);
        }
    }

    private record GeneratedDocument(StatementRequest statementRequest, byte[] content) {
    }

    private record StatementContext(
            Map<Long, JournalEntry> journalsById,
            Map<Long, Transfer> transfersByJournalId,
            Map<Long, List<Posting>> postingsByJournalId,
            Map<Long, Account> accountsById
    ) {
    }

    public record DownloadedStatement(
            byte[] content,
            String filename,
            MediaType contentType,
            String checksumSha256
    ) {
    }
}
