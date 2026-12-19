package com.erp.ledger.domain.model;

import com.erp.ledger.adapter.out.bootstrap.StarterChartOfAccounts;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.erp.ledger.domain.model.AccountKind.*;
import static com.erp.ledger.domain.model.AccountType.*;

final class ChartOfAccountsChecks {
    record Check(String name, Runnable test) {}

    static List<Check> cases() {
        return List.of(
            new Check("starter chart has five roots and 31 unique accounts", () -> {
                var chart = StarterChartOfAccounts.create();
                require(chart.roots().size() == 5, "Expected five roots");
                require(chart.accounts().size() == 31, "Expected 31 accounts");
                require(chart.findByCode("1120").orElseThrow().type() == ASSET, "Expected bank asset");
                require(chart.childrenOf("1100").size() == 5, "Expected current asset children");
            }),
            new Check("valid posting references are accepted", () ->
                StarterChartOfAccounts.create().validatePosting(entry("1510", "1120"))),
            new Check("summary account cannot receive a posting", () ->
                rejects(() -> StarterChartOfAccounts.create().validatePosting(entry("1000", "1120")))),
            new Check("unknown account cannot receive a posting", () ->
                rejects(() -> StarterChartOfAccounts.create().validatePosting(entry("missing", "1120")))),
            new Check("inactive posting account is rejected", () -> {
                var chart = StarterChartOfAccounts.create().withAccount(
                        new Account("inactive", "1199", "Inactive", ASSET, "1100", POSTING, false));
                rejects(() -> chart.validatePosting(entry("inactive", "1120")));
            }),
            new Check("duplicate id rejected", () -> rejects(() -> new ChartOfAccounts(List.of(
                account("id", "1000", null, SUMMARY, ASSET), account("id", "1001", null, POSTING, ASSET))))),
            new Check("duplicate code rejected", () -> rejects(() -> new ChartOfAccounts(List.of(
                account("a", "1000", null, SUMMARY, ASSET), account("b", "1000", null, POSTING, ASSET))))),
            new Check("missing parent rejected", () -> rejects(() -> new ChartOfAccounts(List.of(
                account("a", "1001", "missing", POSTING, ASSET))))),
            new Check("posting parent rejected", () -> rejects(() -> new ChartOfAccounts(List.of(
                account("a", "1000", null, POSTING, ASSET), account("b", "1001", "a", POSTING, ASSET))))),
            new Check("mismatched parent account type rejected", () -> rejects(() -> new ChartOfAccounts(List.of(
                account("a", "1000", null, SUMMARY, ASSET), account("b", "2001", "a", POSTING, LIABILITY))))),
            new Check("self-parent rejected", () -> rejects(() -> account("a", "1000", "a", SUMMARY, ASSET))),
            new Check("hierarchy cycles rejected", () -> rejects(() -> new ChartOfAccounts(List.of(
                account("a", "1000", "b", SUMMARY, ASSET), account("b", "1001", "a", SUMMARY, ASSET))))),
            new Check("custom account code and opaque identifier supported", () -> {
                var chart = new ChartOfAccounts(List.of(
                        account("root-id", "A", null, SUMMARY, ASSET),
                        account("child-id", "00512", "root-id", POSTING, ASSET)));
                require(chart.findByCode("00512").orElseThrow().id().equals("child-id"), "Codes must remain strings");
                require(chart.requirePostableAccount("child-id").code().equals("00512"), "Account identity is distinct");
            }),
            new Check("creating an account returns a new validated chart", () -> {
                var original = StarterChartOfAccounts.create();
                var updated = original.withAccount(account("extra", "1160", "1100", POSTING, ASSET));
                require(original.findByCode("1160").isEmpty(), "Original chart changed");
                require(updated.findByCode("1160").isPresent(), "Account was not added");
            })
        );
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d chart-of-accounts checks passed.%n", cases().size());
    }

    private static Account account(String id, String code, String parent, AccountKind kind, AccountType type) {
        return new Account(id, code, "Test account", type, parent, kind, true);
    }

    private static JournalEntry entry(String debit, String credit) {
        return new JournalEntry("test", LocalDate.of(2026, 12, 19), "ref", "Equipment purchase", LedgerCurrency.of("EUR"), List.of(
                JournalEntryLine.debit(debit, new BigDecimal("1000")),
                JournalEntryLine.credit(credit, new BigDecimal("1000"))));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void rejects(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Invalid chart or posting accepted");
    }
}
