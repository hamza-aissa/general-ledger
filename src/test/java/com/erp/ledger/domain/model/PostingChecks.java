package com.erp.ledger.domain.model;

import com.erp.ledger.adapter.out.bootstrap.StarterChartOfAccounts;
import com.erp.ledger.adapter.out.bootstrap.StarterAccountCreationRules;
import com.erp.ledger.application.service.AccountCreationGuide;
import com.erp.ledger.adapter.out.persistence.InMemoryLedgerStore;
import com.erp.ledger.application.exception.IdempotencyConflictException;
import com.erp.ledger.application.port.in.PostJournalEntryUseCase.Command;
import com.erp.ledger.application.port.in.PostJournalEntryUseCase.Result;
import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.application.service.PostingService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class PostingChecks {
    record Check(String name, Runnable test) {}
    record Fixture(InMemoryLedgerStore store, PostingService service, AtomicInteger generatedIds) {}

    static List<Check> cases() {
        return List.of(
            new Check("direct posting saves full entry, period and source metadata", () -> {
                var fixture = fixture();
                var result = fixture.service().post(command("request-1", "1000"));
                require(!result.replayed(), "New post was marked as replay");
                require(result.posting().entry().id().equals("entry-1"), "Unexpected generated id");
                require(result.posting().periodId().equals("2026-12"), "Wrong accounting period");
                require(result.posting().sourceModule().equals("purchasing"), "Missing source");
                require(result.posting().entry().reference().equals("INV-123"), "Missing reference");
                require(count(fixture) == 1, "Entry was not stored");
                require(fixture.store().inTransaction(s -> s.findByEntryId("entry-1").orElseThrow())
                        .equals(result.posting()), "Entry lookup did not find the posting");
            }),
            new Check("same id and payload returns original result once", () -> {
                var f = fixture();
                var first = f.service().post(command("same", "1000"));
                var second = f.service().post(command("same", "1000"));
                require(second.replayed() && second.posting().equals(first.posting()), "Original receipt not returned");
                require(count(f) == 1 && f.generatedIds().get() == 1, "Duplicate entry created or id generated");
            }),
            new Check("decimal formatting differences do not create conflict", () -> {
                var f = fixture();
                f.service().post(command("same", "1000.00"));
                require(f.service().post(command("same", "1000")).replayed(), "Same decimal value rejected");
            }),
            new Check("same request id with a different amount rejected", () -> {
                var f = fixture();
                f.service().post(command("same", "1000"));
                conflicts(() -> f.service().post(command("same", "2000")));
                require(count(f) == 1, "Conflicting operation was inserted");
            }),
            new Check("same request id with changed source metadata rejected", () -> {
                var f = fixture();
                var original = command("same", "1000");
                f.service().post(original);
                conflicts(() -> f.service().post(new Command("same", "other", original.reference(),
                        original.description(), original.postingDate(), original.currency(), original.lines())));
                require(count(f) == 1, "Conflicting operation stored");
            }),
            new Check("same request id with changed posting date or reordered lines rejected", () -> {
                var f = fixture();
                var original = command("same", "1000");
                f.service().post(original);
                conflicts(() -> f.service().post(new Command("same", original.sourceModule(), original.reference(),
                        original.description(), original.postingDate().plusDays(1), original.currency(), original.lines())));
                conflicts(() -> f.service().post(new Command("same", original.sourceModule(), original.reference(),
                        original.description(), original.postingDate(), original.currency(), original.lines().reversed())));
                require(count(f) == 1, "Modified request was stored");
            }),
            new Check("guided account creation and posting share the store", () -> {
                var f = fixture();
                var guide = StarterAccountCreationRules.create();
                var account = f.store().inTransaction(s -> {
                    var prepared = guide.create(s.chart(), new AccountCreationGuide.Request(
                            "internet-expenses", "Internet expenses", AccountCreationGuide.Nature.SPENT_COST,
                            AccountCreationGuide.Detail.OPERATING_COST));
                    s.replaceChart(prepared.chart());
                    return prepared.account();
                });
                require(account.code().equals("5260"), "Unexpected guided account code");
                f.service().post(commandWithDebit("internet", account.id(), "100"));
                require(count(f) == 1, "Posting to the new account failed");
            }),
            new Check("same business reference with different request id can post twice", () -> {
                var f = fixture();
                f.service().post(command("first", "1000"));
                f.service().post(command("second", "1000"));
                require(count(f) == 2, "Business reference incorrectly treated as idempotency key");
            }),
            new Check("unbalanced transaction leaves no stored entry", () -> {
                var f = fixture();
                var c = command("bad", "1000");
                rejects(() -> f.service().post(new Command(c.requestId(), c.sourceModule(), c.reference(),
                        c.description(), c.postingDate(), c.currency(), List.of(
                        JournalEntryLine.debit("1510", money("1000")), JournalEntryLine.credit("1120", money("999"))))));
                require(count(f) == 0, "Invalid posting was saved");
            }),
            new Check("unknown or summary account leaves no stored entry", () -> {
                var f = fixture();
                rejects(() -> f.service().post(commandWithDebit("bad1", "missing", "1000")));
                rejects(() -> f.service().post(commandWithDebit("bad2", "1000", "1000")));
                require(count(f) == 0, "Invalid posting was saved");
            }),
            new Check("inactive account posting rejected", () -> {
                var f = fixture();
                f.store().inTransaction(s -> {
                    s.replaceChart(s.chart().withAccount(new Account("new", "1199", "Inactive",
                            AccountType.ASSET, "1100", AccountKind.POSTING, false)));
                    return null;
                });
                rejects(() -> f.service().post(commandWithDebit("bad", "new", "1000")));
                require(count(f) == 0, "Inactive account was posted");
            }),
            new Check("closed or missing accounting period rejects new postings", () -> {
                var f = fixture();
                closeDecember(f);
                rejects(() -> f.service().post(command("closed", "1000")));
                var c = command("missing", "1000");
                rejects(() -> f.service().post(new Command(c.requestId(), c.sourceModule(), c.reference(),
                        c.description(), LocalDate.of(2027, 1, 1), c.currency(), c.lines())));
                require(count(f) == 0, "Closed or missing period accepted");
            }),
            new Check("successful request retry returns original after period closure", () -> {
                var f = fixture();
                var original = f.service().post(command("success", "1000"));
                closeDecember(f);
                var retry = f.service().post(command("success", "1000"));
                require(retry.replayed() && retry.posting().equals(original.posting()), "Retry after close failed");
                rejects(() -> f.service().post(command("new", "1000")));
                require(count(f) == 1, "Closed period accepted a new posting");
            }),
            new Check("failed request may be corrected and retried", () -> {
                var f = fixture();
                rejects(() -> f.service().post(commandWithDebit("retry", "missing", "1000")));
                f.service().post(command("retry", "1000"));
                require(count(f) == 1, "Failed request id was incorrectly consumed");
            }),
            new Check("request id required", () -> rejects(() -> command(" ", "1000"))),
            new Check("transaction rollback undoes insertion and period changes", () -> {
                var f = fixture();
                var c = command("rollback", "1000");
                var entry = new JournalEntry("entry-rollback", c.postingDate(), c.reference(), c.description(), c.currency(), c.lines());
                rejects(() -> f.store().inTransaction(s -> {
                    s.insert(new PostedJournalEntry(c.requestId(), c.sourceModule(), "2026-12", entry));
                    s.replaceCalendar(s.calendar().closePeriod("2026-12"));
                    throw new IllegalArgumentException("Simulated error after writes");
                }));
                require(count(f) == 0, "Insert was not rolled back");
                f.store().inTransaction(s -> s.calendar().requireOpenPeriod(c.postingDate()));
            }),
            new Check("duplicate generated journal id rejected atomically", () -> {
                var f = fixture();
                var service = new PostingService(f.store(), () -> "fixed-id");
                service.post(command("first", "1000"));
                rejects(() -> service.post(command("second", "1000")));
                require(count(f) == 1, "Duplicate generated id was stored");
            }),
            new Check("expired session cannot mutate store", () -> {
                var f = fixture();
                LedgerStore.Session expired = f.store().inTransaction(s -> s);
                try {
                    expired.postings();
                } catch (IllegalStateException expected) {
                    return;
                }
                throw new AssertionError("Session survived transaction");
            }),
            new Check("concurrent identical retries save exactly one entry", PostingChecks::concurrentRetry)
        );
    }

    private static void concurrentRetry() {
        var f = fixture();
        var executor = Executors.newFixedThreadPool(2);
        try {
            var start = new CountDownLatch(1);
            var a = executor.submit(() -> { start.await(); return f.service().post(command("race", "1000")); });
            var b = executor.submit(() -> { start.await(); return f.service().post(command("race", "1000")); });
            start.countDown();
            Result first = a.get(5, TimeUnit.SECONDS);
            Result second = b.get(5, TimeUnit.SECONDS);
            require(first.posting().equals(second.posting()), "Concurrent calls returned different entries");
            require(first.replayed() != second.replayed(), "Expected one execution and one replay");
            require(count(f) == 1, "Race inserted duplicate entry");
        } catch (Exception ex) {
            throw new AssertionError("Concurrent posting check failed", ex);
        } finally {
            executor.shutdownNow();
        }
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d posting checks passed.%n", cases().size());
    }

    private static Fixture fixture() {
        var store = new InMemoryLedgerStore(StarterChartOfAccounts.create(),
                AccountingCalendar.monthly(2026, PeriodStatus.OPEN), LedgerCurrency.of("EUR"));
        var ids = new AtomicInteger();
        return new Fixture(store, new PostingService(store, () -> "entry-" + ids.incrementAndGet()), ids);
    }

    private static Command command(String request, String amount) {
        return commandWithDebit(request, "1510", amount);
    }

    private static Command commandWithDebit(String request, String debit, String amount) {
        return new Command(request, "purchasing", "INV-123", "Equipment purchase", LocalDate.of(2026, 12, 19),
                LedgerCurrency.of("EUR"), List.of(JournalEntryLine.debit(debit, money(amount)), JournalEntryLine.credit("1120", money(amount))));
    }

    private static void closeDecember(Fixture f) {
        f.store().inTransaction(s -> {
            s.replaceCalendar(s.calendar().closePeriod("2026-12"));
            return null;
        });
    }
    private static int count(Fixture f) { return f.store().inTransaction(s -> s.postings().size()); }
    private static BigDecimal money(String amount) { return new BigDecimal(amount); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid posting accepted");
    }
    private static void conflicts(Runnable action) {
        try { action.run(); } catch (IdempotencyConflictException expected) { return; }
        throw new AssertionError("Conflicting retry accepted");
    }
}
