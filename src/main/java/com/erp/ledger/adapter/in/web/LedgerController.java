package com.erp.ledger.adapter.in.web;

import com.erp.ledger.application.port.in.*;
import com.erp.ledger.adapter.out.persistence.jpa.LedgerProvisioner;
import com.erp.ledger.application.service.AccountCreationGuide;
import com.erp.ledger.domain.model.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Standard Spring MVC controllers; domain entities are not exposed as JPA resources. */
@RestController
@RequestMapping("/api/v1/ledger")
public class LedgerController {
    private final LedgerProvisioner provisioner;
    private final PostJournalEntryUseCase posting;
    private final ReverseJournalEntryUseCase reversal;
    private final LedgerReportingUseCase reporting;
    private final LedgerAdministrationUseCase administration;

    public LedgerController(PostJournalEntryUseCase posting, ReverseJournalEntryUseCase reversal,
                            LedgerReportingUseCase reporting, LedgerAdministrationUseCase administration,
                            LedgerProvisioner provisioner) {
        this.provisioner = provisioner;
        this.posting = posting;
        this.reversal = reversal;
        this.reporting = reporting;
        this.administration = administration;
    }

    @PostMapping("/initialize")
    public CurrencyResponse initialize() {
        provisioner.initialize();
        return ledger();
    }

    @GetMapping
    public CurrencyResponse ledger() {
        var currency = administration.currency();
        return new CurrencyResponse(currency.code(), currency.fractionDigits());
    }

    @PostMapping("/journal")
    public ResponseEntity<PostingResponse> post(@Valid @RequestBody PostRequest request) {
        var result = posting.post(new PostJournalEntryUseCase.Command(request.requestId(), request.sourceModule(),
                request.reference(), request.description(), request.postingDate(), LedgerCurrency.of(request.currency()),
                request.lines().stream().map(l -> new JournalEntryLine(l.accountId(), l.debit(), l.credit())).toList()));
        return response(result.posting(), result.replayed());
    }

    @PostMapping("/journal/{id}/reverse")
    public ResponseEntity<PostingResponse> reverse(@PathVariable String id, @Valid @RequestBody ReverseRequest request) {
        var result = reversal.reverse(new ReverseJournalEntryUseCase.Command(request.requestId(), id,
                request.sourceModule(), request.postingDate(), request.reason()));
        return response(result.posting(), result.replayed());
    }

    @GetMapping("/journal/{id}")
    public ResponseEntity<PostingResponse> posting(@PathVariable String id) {
        return ResponseEntity.of(administration.posting(id).map(p -> PostingResponse.from(p, false)));
    }

    @GetMapping("/accounts")
    public List<Account> accounts() { return administration.accounts(); }

    @GetMapping("/accounts/questions")
    public AccountCreationGuide.Question<AccountCreationGuide.Nature> firstQuestion() {
        return administration.firstQuestion();
    }

    @GetMapping("/accounts/questions/{nature}")
    public ResponseEntity<AccountCreationGuide.Question<AccountCreationGuide.Detail>> followUp(
            @PathVariable AccountCreationGuide.Nature nature) {
        return administration.followUp(nature).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public Account account(@Valid @RequestBody AccountRequest request) {
        return administration.createAccount(new LedgerAdministrationUseCase.CreateAccount(request.name(),
                request.nature(), request.detail() == null ? AccountCreationGuide.Detail.NONE : request.detail()));
    }

    @GetMapping("/periods")
    public List<AccountingPeriod> periods() { return administration.periods(); }

    @PostMapping("/periods")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountingPeriod period(@Valid @RequestBody PeriodRequest request) {
        return administration.addPeriod(new LedgerAdministrationUseCase.CreatePeriod(request.id(), request.startDate(),
                request.endDate(), request.status()));
    }

    @PostMapping("/periods/monthly")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AccountingPeriod> monthly(@Valid @RequestBody MonthlyRequest request) {
        return administration.addMonthlyPeriods(request.year(), request.status());
    }

    @PostMapping("/periods/{id}/close")
    public AccountingPeriod close(@PathVariable String id) { return administration.closePeriod(id); }

    @GetMapping("/reports/trial-balance")
    public TrialBalanceResponse trialBalance(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        var report = reporting.trialBalance(new ReportRange(from, to));
        return new TrialBalanceResponse(from, to, report.currency().code(), report.rows().stream()
                .map(row -> new TrialRow(row.account(), row.depth(), BalanceResponse.from(row.balance()))).toList(),
                report.totals(), report.totals().isBalanced());
    }

    @GetMapping("/reports/journal")
    public List<PostingResponse> journal(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (java.time.temporal.ChronoUnit.DAYS.between(from, to) > 366) {
            throw new IllegalArgumentException("Journal export range is limited to 366 days");
        }
        return reporting.journal(new ReportRange(from, to)).stream()
                .map(entry -> PostingResponse.from(entry, false)).toList();
    }

    @GetMapping("/reports/general-ledger/{accountId}")
    public GeneralLedgerResponse generalLedger(@PathVariable String accountId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        var report = reporting.generalLedger(accountId, new ReportRange(from, to));
        return new GeneralLedgerResponse(from, to, report.currency().code(), report.account(),
                BalanceResponse.from(report.balance()), report.movements());
    }

    private static ResponseEntity<PostingResponse> response(PostedJournalEntry entry, boolean replayed) {
        return ResponseEntity.status(replayed ? HttpStatus.OK : HttpStatus.CREATED)
                .body(PostingResponse.from(entry, replayed));
    }

    public record CurrencyResponse(String currency, int fractionDigits) {}
    public record LineRequest(@NotBlank String accountId, @NotNull BigDecimal debit, @NotNull BigDecimal credit) {}
    public record PostRequest(@NotBlank String requestId, String sourceModule, String reference, String description,
                              @NotNull LocalDate postingDate, @NotBlank String currency,
                              @NotNull @Size(min = 2) List<@NotNull @Valid LineRequest> lines) {}
    public record ReverseRequest(@NotBlank String requestId, String sourceModule, @NotNull LocalDate postingDate,
                                 @NotBlank String reason) {}
    public record AccountRequest(@NotBlank String name, @NotNull AccountCreationGuide.Nature nature,
                                 AccountCreationGuide.Detail detail) {}
    public record PeriodRequest(@NotBlank String id, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
                                @NotNull PeriodStatus status) {}
    public record MonthlyRequest(@NotNull Integer year, @NotNull PeriodStatus status) {}
    public record PostingResponse(String entryId, String requestId, String sourceModule, String periodId,
                                  LocalDate postingDate, String reference, String description, String currency,
                                  String reversalOf, boolean replayed, List<JournalEntryLine> lines,
                                  BigDecimal totalDebit, BigDecimal totalCredit) {
        static PostingResponse from(PostedJournalEntry posting, boolean replayed) {
            var entry = posting.entry();
            return new PostingResponse(entry.id(), posting.requestId(), posting.sourceModule(), posting.periodId(),
                    entry.postingDate(), entry.reference(), entry.description(), entry.currency().code(),
                    posting.reversalOf(), replayed, entry.lines(), entry.totalDebit(), entry.totalCredit());
        }
    }
    public record BalanceResponse(BigDecimal openingBalance, BigDecimal periodDebits,
                                  BigDecimal periodCredits, BigDecimal closingBalance) {
        static BalanceResponse from(LedgerBalance balance) {
            return new BalanceResponse(balance.openingBalance(), balance.periodDebits(), balance.periodCredits(),
                    balance.closingBalance());
        }
    }
    public record TrialRow(Account account, int depth, BalanceResponse balance) {}
    public record TrialBalanceResponse(LocalDate from, LocalDate to, String currency, List<TrialRow> rows,
                                       LedgerReportingUseCase.TrialBalanceTotals totals, boolean balanced) {}
    public record GeneralLedgerResponse(LocalDate from, LocalDate to, String currency, Account account,
                                        BalanceResponse balance, List<LedgerReportingUseCase.Movement> movements) {}
}
