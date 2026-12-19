package com.erp.ledger.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Identical checks can run with the JDK alone or through JUnit. */
final class JournalEntryChecks {
    record Check(String name, Runnable test) {}

    static List<Check> cases() {
        return List.of(
            new Check("balanced entry and exact arithmetic", () -> {
                var entry = entry(List.of(debit("equipment", "1000.00"), credit("bank", "1000")));
                equalAmount("1000", entry.totalDebit());
                equalAmount("1000", entry.totalCredit());
            }),
            new Check("compound posting with multiple debits", () -> {
                var entry = entry(List.of(debit("equipment", "1000"), debit("fees", "20.50"),
                        credit("bank", "1020.50")));
                equalAmount("1020.50", entry.totalDebit());
            }),
            new Check("decimal arithmetic is exact", () -> {
                var entry = entry(List.of(debit("a", "0.1"), debit("b", "0.2"), credit("c", "0.3")));
                equalAmount("0.3", entry.totalDebit());
            }),
            new Check("unbalanced entry rejected", () ->
                rejects(() -> entry(List.of(debit("equipment", "1000"), credit("bank", "999"))))),
            new Check("single line rejected", () -> rejects(() -> entry(List.of(debit("a", "1"))))),
            new Check("empty entry rejected", () -> rejects(() -> entry(List.of()))),
            new Check("line with both debit and credit rejected", () ->
                rejects(() -> new JournalEntryLine("a", money("1"), money("1")))),
            new Check("zero line rejected", () ->
                rejects(() -> new JournalEntryLine("a", BigDecimal.ZERO, BigDecimal.ZERO))),
            new Check("negative amount rejected", () -> rejects(() -> debit("a", "-1"))),
            new Check("blank account identifier rejected", () -> rejects(() -> debit(" ", "1"))),
            new Check("entry lines defensively copied and immutable", () -> {
                var original = new ArrayList<>(List.of(debit("equipment", "1"), credit("bank", "1")));
                var entry = entry(original);
                original.clear();
                if (entry.lines().size() != 2) throw new AssertionError("Input mutated the aggregate");
                try {
                    entry.lines().clear();
                } catch (UnsupportedOperationException expected) {
                    return;
                }
                throw new AssertionError("Entry lines were mutable");
            })
        );
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d checks passed.%n", cases().size());
    }

    private static JournalEntry entry(List<JournalEntryLine> lines) {
        return new JournalEntry("entry-1", LocalDate.of(2026, 12, 19), "INV-1", "Test entry", LedgerCurrency.of("EUR"), lines);
    }
    private static JournalEntryLine debit(String account, String amount) {
        return JournalEntryLine.debit(account, money(amount));
    }
    private static JournalEntryLine credit(String account, String amount) {
        return JournalEntryLine.credit(account, money(amount));
    }
    private static BigDecimal money(String amount) { return new BigDecimal(amount); }
    private static void equalAmount(String expected, BigDecimal actual) {
        if (money(expected).compareTo(actual) != 0) {
            throw new AssertionError("Expected " + expected + " but got " + actual);
        }
    }
    private static void rejects(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid entry or line was accepted");
    }
}
