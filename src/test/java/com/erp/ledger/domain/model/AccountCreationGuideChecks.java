package com.erp.ledger.domain.model;

import com.erp.ledger.adapter.out.bootstrap.StarterChartOfAccounts;
import com.erp.ledger.adapter.out.bootstrap.StarterAccountCreationRules;
import com.erp.ledger.application.service.AccountCreationGuide;
import com.erp.ledger.application.service.AccountCreationGuide.*;
import java.util.List;
import java.util.Map;

import static com.erp.ledger.application.service.AccountCreationGuide.Nature.*;
import static com.erp.ledger.application.service.AccountCreationGuide.Detail.*;
import static com.erp.ledger.domain.model.AccountType.*;

final class AccountCreationGuideChecks {
    record Check(String name, Runnable test) {}

    static List<Check> cases() {
        return List.of(
            route("short-term resource", RESOURCE, CURRENT, ASSET, "1100", "1160"),
            route("long-term resource", RESOURCE, NON_CURRENT, ASSET, "1500", "1530"),
            route("short-term obligation", OBLIGATION, CURRENT, LIABILITY, "2100", "2140"),
            route("long-term obligation", OBLIGATION, NON_CURRENT, LIABILITY, "2500", "2520"),
            route("owner interest", OWNERS_INTEREST, NONE, EQUITY, "3000", "3110"),
            route("income", EARNED_INCOME, NONE, REVENUE, "4000", "4110"),
            route("direct cost", SPENT_COST, DIRECT_COST, EXPENSE, "5000", "5110"),
            route("operating cost", SPENT_COST, OPERATING_COST, EXPENSE, "5200", "5260"),
            new Check("question branching follows business answers", () -> {
                var guide = StarterAccountCreationRules.create();
                require(guide.firstQuestion().choices().size() == 6, "Missing first answers");
                require(guide.followUp(RESOURCE).isPresent(), "Missing resource question");
                require(guide.followUp(SPENT_COST).isPresent(), "Missing cost question");
                require(guide.followUp(EARNED_INCOME).isEmpty(), "Unexpected income question");
            }),
            new Check("unknown classification requires review", () ->
                rejects(() -> guide().create(chart(), new Request("new", "Special", Nature.UNSURE, NONE)))),
            new Check("uncertain follow-up requires review", () ->
                rejects(() -> guide().create(chart(), new Request("new", "Special", RESOURCE, Detail.UNSURE)))),
            new Check("missing or inconsistent follow-up rejected", () -> {
                rejects(() -> guide().create(chart(), new Request("new", "Test", RESOURCE, NONE)));
                rejects(() -> guide().create(chart(), new Request("new", "Test", EARNED_INCOME, CURRENT)));
                rejects(() -> guide().create(chart(), new Request("new", "Test", SPENT_COST, CURRENT)));
            }),
            new Check("sibling duplicate name rejected regardless of case and spaces", () ->
                rejects(() -> guide().create(chart(), new Request("new", " bank ", RESOURCE, CURRENT)))),
            new Check("empty account name rejected", () ->
                rejects(() -> guide().create(chart(), new Request("new", "  ", RESOURCE, CURRENT)))),
            new Check("sequential allocation avoids existing codes", () -> {
                var first = guide().create(chart(), new Request("a", "Extra Bank", RESOURCE, CURRENT));
                var second = guide().create(first.chart(), new Request("b", "Another Bank", RESOURCE, CURRENT));
                require(first.account().code().equals("1160"), "Unexpected first code");
                require(second.account().code().equals("1170"), "Did not skip allocated code");
            }),
            new Check("full configured numbering range rejected", () -> {
                var restricted = new AccountCreationGuide(Map.of(
                        new Classification(RESOURCE, CURRENT), new Rule("1100", ASSET, 1110, 1150, 10)));
                rejects(() -> restricted.create(chart(), new Request("new", "Test", RESOURCE, CURRENT)));
            }),
            new Check("missing or wrongly configured parent rejected", () -> {
                var missing = new AccountCreationGuide(Map.of(
                        new Classification(RESOURCE, CURRENT), new Rule("unknown", ASSET, 1160, 1190, 10)));
                var wrong = new AccountCreationGuide(Map.of(
                        new Classification(RESOURCE, CURRENT), new Rule("1120", ASSET, 1160, 1190, 10)));
                rejects(() -> missing.create(chart(), new Request("new", "Test", RESOURCE, CURRENT)));
                rejects(() -> wrong.create(chart(), new Request("new", "Test", RESOURCE, CURRENT)));
            }),
            new Check("inactive parent rejected", () -> {
                var inactive = new ChartOfAccounts(List.of(new Account("root", "1100", "Inactive",
                        ASSET, null, AccountKind.SUMMARY, false)));
                rejects(() -> guide().create(inactive, new Request("new", "Test", RESOURCE, CURRENT)));
            }),
            new Check("duplicate account id rejected", () ->
                rejects(() -> guide().create(chart(), new Request("1120", "Extra Bank", RESOURCE, CURRENT))))
        );
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d guided account-creation checks passed.%n", cases().size());
    }

    private static Check route(String name, Nature nature, Detail detail, AccountType type, String parent, String code) {
        return new Check(name + " routed to " + parent, () -> {
            var original = chart();
            var result = guide().create(original, new Request("user-id", "Example New Account", nature, detail));
            var created = result.account();
            require(created.type() == type, "Incorrect type");
            require(created.parentId().equals(parent), "Incorrect parent");
            require(created.code().equals(code), "Incorrect assigned code: " + created.code());
            require(created.acceptsPostings(), "Created account is not postable");
            require(result.chart().findById("user-id").orElseThrow().equals(created), "Account was not added");
            require(original.findById("user-id").isEmpty(), "Original chart modified");
        });
    }
    private static AccountCreationGuide guide() { return StarterAccountCreationRules.create(); }
    private static ChartOfAccounts chart() { return StarterChartOfAccounts.create(); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid request accepted");
    }
}
