package com.erp.ledger.domain.model;

import com.erp.ledger.adapter.out.bootstrap.StarterChartOfAccounts;
import com.erp.ledger.adapter.out.persistence.InMemoryLedgerStore;
import com.erp.ledger.application.port.in.LedgerReportingUseCase;
import com.erp.ledger.application.port.in.PostJournalEntryUseCase;
import com.erp.ledger.application.port.in.ReverseJournalEntryUseCase;
import com.erp.ledger.application.service.LedgerReportingService;
import com.erp.ledger.application.service.PostingService;
import com.erp.ledger.application.service.ReversalService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

final class ReportingChecks {
    record Check(String name, Runnable test) {}
    record Fixture(InMemoryLedgerStore store, PostingService post, ReversalService reverse, LedgerReportingService reports) {}
    private static final LedgerCurrency EUR = LedgerCurrency.of("EUR");
    private static final ReportRange DEC = new ReportRange(date("2026-12-01"), date("2026-12-31"));

    static List<Check> cases() {
        return List.of(
            new Check("opening movements and closing balances match transaction history", () -> {
                var f = standardFixture();
                var report = f.reports().trialBalance(DEC);
                balance(report, "1120", "5000", "2000", "1000", "6000");
                balance(report, "3100", "-5000", "0", "0", "-5000");
                balance(report, "4100", "0", "0", "2000", "-2000");
                balance(report, "5220", "0", "1000", "0", "1000");
                require(report.currency().equals(EUR), "Currency not preserved");
            }),
            new Check("trial balance totals equal without double-counting summaries", () -> {
                var report = standardFixture().reports().trialBalance(DEC);
                var totals = report.totals();
                equal("5000", totals.openingDebit());
                equal("5000", totals.openingCredit());
                equal("3000", totals.periodDebits());
                equal("3000", totals.periodCredits());
                equal("7000", totals.closingDebit());
                equal("7000", totals.closingCredit());
                require(totals.isBalanced(), "Trial balance should be balanced");
            }),
            new Check("hierarchical summary rows aggregate descendants", () -> {
                var f = standardFixture();
                post(f, "equipment", "2026-12-15", "1510", "1120", "400");
                var report = f.reports().trialBalance(DEC);
                balance(report, "1000", "5000", "2400", "1400", "6000");
                balance(report, "1100", "5000", "2000", "1400", "5600");
                balance(report, "1500", "0", "400", "0", "400");
                balance(report, "5200", "0", "1000", "0", "1000");
                require(row(report, "1000").depth() == 0 && row(report, "1100").depth() == 1
                        && row(report, "1120").depth() == 2, "Incorrect depth");
            }),
            new Check("empty ledger returns chart rows at zero and balanced totals", () -> {
                var report = fixture().reports().trialBalance(DEC);
                require(report.rows().size() == 31, "Missing zero-balance accounts");
                require(report.totals().isBalanced(), "Empty ledger should balance");
                equal("0", report.totals().closingDebit());
                equal("0", report.totals().periodCredits());
            }),
            new Check("report date boundaries are inclusive and future movements excluded", () -> {
                var f = fixture();
                post(f, "opening", "2026-11-30", "1120", "3100", "50");
                post(f, "start", "2026-12-01", "1120", "4100", "20");
                post(f, "end", "2026-12-31", "1120", "4100", "30");
                var range = new ReportRange(date("2026-12-01"), date("2026-12-01"));
                balance(f.reports().trialBalance(range), "1120", "50", "20", "0", "70");
                balance(f.reports().trialBalance(DEC), "1120", "50", "50", "0", "100");
            }),
            new Check("detailed ledger includes opening balance, line references and running balances", () -> {
                var ledger = standardFixture().reports().generalLedger("1120", DEC);
                equal("5000", ledger.balance().openingBalance());
                require(ledger.movements().size() == 2, "Expected only two movements in range");
                var first = ledger.movements().get(0);
                require(first.reference().equals("sale") && first.sourceModule().equals("test")
                        && first.accountCode().equals("1120") && first.lineNumber() == 1, "Missing source line metadata");
                equal("7000", first.runningBalance());
                equal("6000", ledger.movements().get(1).runningBalance());
                equal("6000", ledger.balance().closingBalance());
            }),
            new Check("summary ledger includes all child accounts and their true source lines", () -> {
                var f = standardFixture();
                post(f, "equipment", "2026-12-15", "1510", "1120", "400");
                var ledger = f.reports().generalLedger("1000", DEC);
                require(ledger.movements().size() == 4, "Expected transfer debit and credit");
                require(ledger.movements().stream().anyMatch(m -> m.accountCode().equals("1510")), "Missing equipment leg");
                equal("2400", ledger.balance().periodDebits());
                equal("1400", ledger.balance().periodCredits());
                equal("6000", ledger.balance().closingBalance());
            }),
            new Check("closed-period historical postings still contribute opening balances", () -> {
                var f = standardFixture();
                f.store().inTransaction(s -> {
                    s.replaceCalendar(s.calendar().closePeriod("2026-11").closePeriod("2026-12"));
                    return null;
                });
                equal("6000", f.reports().generalLedger("1120", DEC).balance().closingBalance());
            }),
            new Check("inactive accounts retain historical balances", () -> {
                var f = standardFixture();
                f.store().inTransaction(s -> {
                    s.replaceChart(new ChartOfAccounts(s.chart().accounts().stream().map(a -> a.id().equals("1120")
                            ? new Account(a.id(), a.code(), a.name(), a.type(), a.parentId(), a.kind(), false) : a).toList()));
                    return null;
                });
                var balance = row(f.reports().trialBalance(DEC), "1120");
                require(!balance.account().active(), "Wrong account state");
                equal("6000", balance.balance().closingBalance());
            }),
            new Check("later reversal affects later movement only and retains traceability", () -> {
                var f = fixture();
                var original = post(f, "original", "2026-11-30", "1510", "1120", "1000");
                f.reverse().reverse(new ReverseJournalEntryUseCase.Command("reverse", original.entry().id(),
                        "manual", date("2026-12-01"), "Incorrect amount"));
                post(f, "correct", "2026-12-02", "1510", "1120", "100");
                var nov = new ReportRange(date("2026-11-01"), date("2026-11-30"));
                balance(f.reports().trialBalance(nov), "1510", "0", "1000", "0", "1000");
                balance(f.reports().trialBalance(DEC), "1510", "1000", "100", "1000", "100");
                var report = f.reports().generalLedger("1510", DEC);
                require(report.movements().get(0).reversalOf().equals(original.entry().id()), "Missing reversal link");
                equal("0", report.movements().get(0).runningBalance());
                equal("100", report.movements().get(1).runningBalance());
            }),
            new Check("same-day entries and repeated account lines are deterministically retained", () -> {
                var f = fixture();
                f.post().post(new PostJournalEntryUseCase.Command("compound", "test", "ref", "two lines",
                        date("2026-12-05"), EUR, List.of(JournalEntryLine.debit("1120", money("10")),
                        JournalEntryLine.debit("1120", money("20")), JournalEntryLine.credit("4100", money("30")))));
                post(f, "sale-2", "2026-12-05", "1120", "4100", "7");
                var ledger = f.reports().generalLedger("1120", DEC);
                require(ledger.movements().size() == 3, "Repeated account lines were merged");
                require(ledger.movements().get(0).lineNumber() == 1 && ledger.movements().get(1).lineNumber() == 2,
                        "Line order not preserved");
                equal("37", ledger.movements().getLast().runningBalance());
            }),
            new Check("unknown account and invalid report dates rejected", () -> {
                rejects(() -> fixture().reports().generalLedger("missing", DEC));
                rejects(() -> new ReportRange(date("2026-12-31"), date("2026-12-01")));
            }),
            new Check("reads do not change stored journal entries", () -> {
                var f = standardFixture();
                var before = f.store().inTransaction(s -> s.postings());
                f.reports().trialBalance(DEC);
                f.reports().generalLedger("1000", DEC);
                require(f.store().inTransaction(s -> s.postings()).equals(before), "Reporting changed history");
            }),
            new Check("journal export includes original and reversal entries in range only", () -> {
                var f = standardFixture();
                var original = post(f, "original", "2026-12-15", "1510", "1120", "100");
                f.reverse().reverse(new ReverseJournalEntryUseCase.Command("reversal", original.entry().id(),
                        "manual", date("2026-12-16"), "Correction"));
                var entries = f.reports().journal(DEC);
                require(entries.size() == 4, "Journal must exclude November opening");
                require(entries.stream().anyMatch(p -> p.entry().id().equals(original.entry().id())), "Original absent");
                require(entries.stream().anyMatch(p -> original.entry().id().equals(p.reversalOf())), "Reversal absent");
                immutable(entries::clear);
            }),
            new Check("report rows and movements are immutable", () -> {
                var f = standardFixture();
                immutable(() -> f.reports().trialBalance(DEC).rows().clear());
                immutable(() -> f.reports().generalLedger("1120", DEC).movements().clear());
            })
        );
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d reporting checks passed.%n", cases().size());
    }

    private static Fixture fixture() {
        var store = new InMemoryLedgerStore(StarterChartOfAccounts.create(),
                AccountingCalendar.monthly(2026, PeriodStatus.OPEN), EUR);
        var ids = new AtomicInteger();
        return new Fixture(store, new PostingService(store, () -> String.format("entry-%04d", ids.incrementAndGet())),
                new ReversalService(store, () -> String.format("entry-%04d", ids.incrementAndGet())),
                new LedgerReportingService(store));
    }

    private static Fixture standardFixture() {
        var f = fixture();
        post(f, "capital", "2026-11-30", "1120", "3100", "5000");
        post(f, "sale", "2026-12-05", "1120", "4100", "2000");
        post(f, "rent", "2026-12-10", "5220", "1120", "1000");
        return f;
    }

    private static PostedJournalEntry post(Fixture f, String ref, String date, String debit, String credit, String amount) {
        return f.post().post(new PostJournalEntryUseCase.Command(ref, "test", ref, ref, date(date), EUR,
                List.of(JournalEntryLine.debit(debit, money(amount)), JournalEntryLine.credit(credit, money(amount))))).posting();
    }
    private static LedgerReportingUseCase.TrialBalanceRow row(LedgerReportingUseCase.TrialBalance report, String code) {
        return report.rows().stream().filter(r -> code.equals(r.account().code())).findFirst().orElseThrow();
    }
    private static void balance(LedgerReportingUseCase.TrialBalance report, String code, String opening,
                                String debits, String credits, String closing) {
        var b = row(report, code).balance();
        equal(opening, b.openingBalance());
        equal(debits, b.periodDebits());
        equal(credits, b.periodCredits());
        equal(closing, b.closingBalance());
    }
    private static LocalDate date(String value) { return LocalDate.parse(value); }
    private static BigDecimal money(String amount) { return new BigDecimal(amount); }
    private static void equal(String expected, BigDecimal actual) {
        require(money(expected).compareTo(actual) == 0, "Expected " + expected + " but got " + actual);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid report accepted");
    }
    private static void immutable(Runnable action) {
        try { action.run(); } catch (UnsupportedOperationException expected) { return; }
        throw new AssertionError("Report was mutable");
    }
}
