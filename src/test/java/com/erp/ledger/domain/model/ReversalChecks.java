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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class ReversalChecks {
    record Check(String name, Runnable test) {}
    record Fixture(InMemoryLedgerStore store, PostingService post, ReversalService reverse) {}
    private static final LocalDate DATE = LocalDate.of(2026, 11, 15);

    static List<Check> cases() {
        return List.of(
            new Check("full reversal swaps each original debit and credit without mutation", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                var reversed = f.reverse().reverse(reversal("reverse", original.entry().id(), DATE)).posting();
                require(reversed.isReversal() && original.entry().id().equals(reversed.reversalOf()), "Missing original link");
                require(original.entry().reference().equals(reversed.entry().reference()), "Lost business reference");
                require(reversed.entry().description().equals("Incorrect amount"), "Missing reason");
                require(!original.entry().id().equals(reversed.entry().id()), "Reversal reused original id");
                for (int i = 0; i < original.entry().lines().size(); i++) {
                    var a = original.entry().lines().get(i);
                    var b = reversed.entry().lines().get(i);
                    require(a.accountId().equals(b.accountId()), "Account changed");
                    equal(a.debit(), b.credit());
                    equal(a.credit(), b.debit());
                }
                require(f.store().inTransaction(s -> s.findByEntryId(original.entry().id()).orElseThrow()).equals(original),
                        "Original was changed");
                require(count(f) == 2, "Expected two separate entries");
            }),
            new Check("compound posting is reversed line for line", () -> {
                var f = fixture();
                var original = f.post().post(new PostJournalEntryUseCase.Command("compound", "purchase", "INV-2",
                        "Equipment and fees", DATE, LedgerCurrency.of("EUR"), List.of(JournalEntryLine.debit("1510", money("1000")),
                        JournalEntryLine.debit("5250", money("20.50")), JournalEntryLine.credit("1120", money("1020.50")))))
                        .posting();
                var reversed = f.reverse().reverse(reversal("reverse", original.entry().id(), DATE)).posting();
                require(reversed.entry().lines().size() == 3, "Missing compound line");
                for (int i = 0; i < original.entry().lines().size(); i++) {
                    equal(original.entry().lines().get(i).debit(), reversed.entry().lines().get(i).credit());
                    equal(original.entry().lines().get(i).credit(), reversed.entry().lines().get(i).debit());
                }
            }),
            new Check("original plus reversal plus corrected posting yields correct net balance", () -> {
                var f = fixture();
                var original = f.post().post(posting("original", "1000")).posting();
                f.reverse().reverse(reversal("reverse", original.entry().id(), DATE));
                f.post().post(posting("corrected", "100"));
                equal(money("100"), balance(f, "1510"));
                equal(money("-100"), balance(f, "1120"));
                require(count(f) == 3, "Expected original reversal and correction");
            }),
            new Check("unknown original rejected", () -> {
                var f = fixture();
                rejects(() -> f.reverse().reverse(reversal("reverse", "missing", DATE)));
                require(count(f) == 0, "Unexpected posting");
            }),
            new Check("reversal requires nonblank reason", () -> rejects(() ->
                new ReverseJournalEntryUseCase.Command("reverse", "entry", "manual", DATE, "  "))),
            new Check("reversal date before original rejected", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                rejects(() -> f.reverse().reverse(reversal("reverse", original.entry().id(), DATE.minusDays(1))));
                require(count(f) == 1, "Unexpected reversal persisted");
            }),
            new Check("closed or missing reversal period rejected", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                close(f, "2026-11");
                rejects(() -> f.reverse().reverse(reversal("reverse", original.entry().id(), DATE)));
                rejects(() -> f.reverse().reverse(reversal("reverse", original.entry().id(), LocalDate.of(2027, 1, 1))));
                require(count(f) == 1, "Unexpected reversal persisted");
            }),
            new Check("reverse closed-period original into later open period", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                close(f, "2026-11");
                var result = f.reverse().reverse(reversal("reverse", original.entry().id(), LocalDate.of(2026, 12, 1)));
                require(result.posting().periodId().equals("2026-12"), "Wrong reversal period");
                require(count(f) == 2, "Reversal not saved");
            }),
            new Check("same request id replays the exact same reversal", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                var command = reversal("reverse", original.entry().id(), DATE);
                var first = f.reverse().reverse(command);
                var second = f.reverse().reverse(command);
                require(!first.replayed() && second.replayed() && first.posting().equals(second.posting()),
                        "Expected existing reversal receipt");
                require(count(f) == 2, "Duplicate reversal posted");
            }),
            new Check("reversal request replay still succeeds after period closes", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                var command = reversal("reverse", original.entry().id(), DATE);
                f.reverse().reverse(command);
                close(f, "2026-11");
                require(f.reverse().reverse(command).replayed(), "Existing result not replayed");
            }),
            new Check("reused reversal request with different reason rejected", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                f.reverse().reverse(reversal("reverse", original.entry().id(), DATE));
                conflicts(() -> f.reverse().reverse(new ReverseJournalEntryUseCase.Command("reverse",
                        original.entry().id(), "manual", DATE, "Changed reason")));
                require(count(f) == 2, "Conflict persisted");
            }),
            new Check("one original cannot receive two full reversals", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                f.reverse().reverse(reversal("reverse-1", original.entry().id(), DATE));
                rejects(() -> f.reverse().reverse(reversal("reverse-2", original.entry().id(), DATE)));
                require(count(f) == 2, "Duplicate reversal persisted");
            }),
            new Check("reversal of reversal rejected", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                var reversed = f.reverse().reverse(reversal("reverse", original.entry().id(), DATE)).posting();
                rejects(() -> f.reverse().reverse(reversal("reverse-again", reversed.entry().id(), DATE)));
                require(count(f) == 2, "Reversal of reversal persisted");
            }),
            new Check("request id shared across posting and reversal operation types", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                conflicts(() -> f.reverse().reverse(reversal("post", original.entry().id(), DATE)));
                var reversed = f.reverse().reverse(reversal("reverse", original.entry().id(), DATE)).posting();
                // Exactly the reversal's payload as a normal posting must still conflict.
                conflicts(() -> f.post().post(new PostJournalEntryUseCase.Command("reverse", reversed.sourceModule(),
                        reversed.entry().reference(), reversed.entry().description(), DATE, reversed.entry().currency(), reversed.entry().lines())));
                require(count(f) == 2, "Cross-operation id collision saved");
            }),
            new Check("inactive original account rejects a new reversal", () -> {
                var f = fixture();
                var original = f.post().post(posting("post", "1000")).posting();
                f.store().inTransaction(s -> {
                    s.replaceChart(new ChartOfAccounts(s.chart().accounts().stream().map(a ->
                            a.id().equals("1510") ? new Account(a.id(), a.code(), a.name(), a.type(),
                                    a.parentId(), a.kind(), false) : a).toList()));
                    return null;
                });
                rejects(() -> f.reverse().reverse(reversal("reverse", original.entry().id(), DATE)));
                require(count(f) == 1, "Reversal against inactive account persisted");
            }),
            new Check("concurrent reversal requests cannot reverse original twice", ReversalChecks::concurrentReversal)
        );
    }

    private static void concurrentReversal() {
        var f = fixture();
        var original = f.post().post(posting("post", "1000")).posting();
        var executor = Executors.newFixedThreadPool(2);
        try {
            var start = new CountDownLatch(1);
            var a = executor.submit(() -> tryReverse(f, start, "a", original.entry().id()));
            var b = executor.submit(() -> tryReverse(f, start, "b", original.entry().id()));
            start.countDown();
            boolean first = a.get(5, TimeUnit.SECONDS);
            boolean second = b.get(5, TimeUnit.SECONDS);
            require(first != second, "Exactly one concurrent request should succeed");
            require(count(f) == 2, "Concurrent reversal duplicated");
        } catch (Exception ex) {
            throw new AssertionError("Concurrent reversal failed", ex);
        } finally {
            executor.shutdownNow();
        }
    }

    private static boolean tryReverse(Fixture f, CountDownLatch start, String request, String entryId)
            throws InterruptedException {
        start.await();
        try {
            f.reverse().reverse(reversal(request, entryId, DATE));
            return true;
        } catch (IllegalArgumentException expected) {
            return false;
        }
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d reversal checks passed.%n", cases().size());
    }

    private static Fixture fixture() {
        var store = new InMemoryLedgerStore(StarterChartOfAccounts.create(),
                AccountingCalendar.monthly(2026, PeriodStatus.OPEN), LedgerCurrency.of("EUR"));
        var ids = new AtomicInteger();
        return new Fixture(store, new PostingService(store, () -> "entry-" + ids.incrementAndGet()),
                new ReversalService(store, () -> "entry-" + ids.incrementAndGet()));
    }

    private static PostJournalEntryUseCase.Command posting(String id, String amount) {
        return new PostJournalEntryUseCase.Command(id, "purchasing", "INV-1", "Equipment purchase", DATE,
                LedgerCurrency.of("EUR"), List.of(JournalEntryLine.debit("1510", money(amount)), JournalEntryLine.credit("1120", money(amount))));
    }

    private static ReverseJournalEntryUseCase.Command reversal(String id, String original, LocalDate date) {
        return new ReverseJournalEntryUseCase.Command(id, original, "manual", date, "Incorrect amount");
    }

    private static void close(Fixture f, String period) {
        f.store().inTransaction(s -> { s.replaceCalendar(s.calendar().closePeriod(period)); return null; });
    }

    private static BigDecimal balance(Fixture f, String account) {
        return f.store().inTransaction(s -> s.postings().stream()
                .flatMap(p -> p.entry().lines().stream()).filter(l -> l.accountId().equals(account))
                .map(l -> l.debit().subtract(l.credit())).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static int count(Fixture f) { return f.store().inTransaction(s -> s.postings().size()); }
    private static BigDecimal money(String value) { return new BigDecimal(value); }
    private static void equal(BigDecimal expected, BigDecimal actual) {
        require(expected.compareTo(actual) == 0, "Expected " + expected + " but got " + actual);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid reversal accepted");
    }
    private static void conflicts(Runnable action) {
        try { action.run(); } catch (IdempotencyConflictException expected) { return; }
        throw new AssertionError("Conflicting request accepted");
    }
}
