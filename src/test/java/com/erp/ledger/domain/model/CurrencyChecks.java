package com.erp.ledger.domain.model;

import com.erp.ledger.adapter.out.bootstrap.StarterChartOfAccounts;
import com.erp.ledger.adapter.out.persistence.InMemoryLedgerStore;
import com.erp.ledger.application.exception.IdempotencyConflictException;
import com.erp.ledger.application.port.in.PostJournalEntryUseCase;
import com.erp.ledger.application.port.in.ReverseJournalEntryUseCase;
import com.erp.ledger.application.service.PostingService;
import com.erp.ledger.application.service.ReversalService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

final class CurrencyChecks {
    record Check(String name, Runnable test) {}
    record Fixture(InMemoryLedgerStore store, PostingService service, ReversalService reversal) {}
    private static final LocalDate DATE = LocalDate.of(2026, 12, 19);

    static List<Check> cases() {
        return List.of(
            new Check("ISO currency fraction digits used for EUR TND and JPY", () -> {
                require(LedgerCurrency.of("EUR").fractionDigits() == 2, "Wrong EUR precision");
                require(LedgerCurrency.of("TND").fractionDigits() == 3, "Wrong TND precision");
                require(LedgerCurrency.of("JPY").fractionDigits() == 0, "Wrong JPY precision");
            }),
            new Check("unknown and unsupported pseudo-currency rejected", () -> {
                rejects(() -> LedgerCurrency.of("INVALID"));
                rejects(() -> LedgerCurrency.of("XXX"));
                rejects(() -> LedgerCurrency.of(" "));
            }),
            new Check("EUR normalizes harmless trailing zeros exactly", () -> {
                var f = fixture("EUR");
                var entry = f.service().post(command("one", "EUR", "1000.5000")).posting().entry();
                require(entry.currency().code().equals("EUR"), "Currency not stored");
                require(entry.totalDebit().equals(new BigDecimal("1000.50")), "Amount not normalized to minor units");
                require(entry.lines().getFirst().credit().equals(new BigDecimal("0.00")), "Zero not normalized");
            }),
            new Check("EUR rejects excess fractional precision without rounding", () -> {
                var f = fixture("EUR");
                rejects(() -> f.service().post(command("one", "EUR", "1000.501")));
                require(count(f) == 0, "Invalid amount was persisted");
            }),
            new Check("TND supports millimes and rejects fourth decimal", () -> {
                var f = fixture("TND");
                var entry = f.service().post(command("one", "TND", "125.375")).posting().entry();
                require(entry.totalDebit().equals(new BigDecimal("125.375")), "Three decimals not preserved");
                rejects(() -> f.service().post(command("two", "TND", "125.3751")));
                require(count(f) == 1, "Invalid posting persisted");
            }),
            new Check("JPY accepts whole units and rejects fractions", () -> {
                var f = fixture("JPY");
                var entry = f.service().post(command("one", "JPY", "100.00")).posting().entry();
                require(entry.totalDebit().equals(new BigDecimal("100")), "JPY not whole units");
                rejects(() -> f.service().post(command("two", "JPY", "100.5")));
                require(count(f) == 1, "Invalid fraction persisted");
            }),
            new Check("foreign currency rejected by posting use case", () -> {
                var f = fixture("TND");
                rejects(() -> f.service().post(command("one", "EUR", "100")));
                require(count(f) == 0, "Mixed currency entry persisted");
            }),
            new Check("different currency under same request id conflicts", () -> {
                var f = fixture("EUR");
                f.service().post(command("same", "EUR", "100"));
                try {
                    f.service().post(command("same", "USD", "100"));
                } catch (IdempotencyConflictException expected) {
                    require(count(f) == 1, "Duplicate posting was created");
                    return;
                }
                throw new AssertionError("Different currency replay accepted");
            }),
            new Check("reversal inherits currency and normalized amounts", () -> {
                var f = fixture("TND");
                var original = f.service().post(command("one", "TND", "125.375")).posting().entry();
                var reversed = f.reversal().reverse(new ReverseJournalEntryUseCase.Command(
                        "reverse", original.id(), "manual", DATE, "Correction")).posting().entry();
                require(reversed.currency().equals(original.currency()), "Reversal changed currency");
                require(reversed.lines().getFirst().credit().equals(new BigDecimal("125.375")), "Wrong reversal amount");
                require(count(f) == 2, "Missing reversal");
            }),
            new Check("in-memory storage rejects foreign currency directly", () -> {
                var f = fixture("EUR");
                var cmd = command("one", "TND", "100");
                var wrong = new JournalEntry("wrong", DATE, cmd.reference(), cmd.description(), cmd.currency(), cmd.lines());
                rejects(() -> f.store().inTransaction(s -> {
                    s.insert(new PostedJournalEntry("one", "test", "2026-12", wrong));
                    return null;
                }));
                require(count(f) == 0, "Store accepted wrong currency");
            }),
            new Check("fractional errors on individual lines cannot be hidden by totals", () -> {
                var f = fixture("EUR");
                var invalid = new PostJournalEntryUseCase.Command("one", "test", "ref", "test", DATE,
                        LedgerCurrency.of("EUR"), List.of(JournalEntryLine.debit("1510", new BigDecimal("0.005")),
                        JournalEntryLine.debit("5250", new BigDecimal("0.005")),
                        JournalEntryLine.credit("1120", new BigDecimal("0.01"))));
                rejects(() -> f.service().post(invalid));
                require(count(f) == 0, "Invalid line precision persisted");
            })
        );
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d currency checks passed.%n", cases().size());
    }

    private static Fixture fixture(String currency) {
        var store = new InMemoryLedgerStore(StarterChartOfAccounts.create(),
                AccountingCalendar.monthly(2026, PeriodStatus.OPEN), LedgerCurrency.of(currency));
        var count = new AtomicInteger();
        return new Fixture(store, new PostingService(store, () -> "entry-" + count.incrementAndGet()),
                new ReversalService(store, () -> "entry-" + count.incrementAndGet()));
    }

    private static PostJournalEntryUseCase.Command command(String request, String currency, String amount) {
        var value = new BigDecimal(amount);
        return new PostJournalEntryUseCase.Command(request, "purchase", "ref", "test", DATE,
                LedgerCurrency.of(currency), List.of(JournalEntryLine.debit("1510", value),
                JournalEntryLine.credit("1120", value)));
    }

    private static int count(Fixture f) { return f.store().inTransaction(s -> s.postings().size()); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid currency or amount accepted");
    }
}
