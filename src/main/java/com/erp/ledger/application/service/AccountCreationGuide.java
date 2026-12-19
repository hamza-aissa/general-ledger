package com.erp.ledger.application.service;

import com.erp.ledger.domain.model.Account;
import com.erp.ledger.domain.model.AccountKind;
import com.erp.ledger.domain.model.AccountType;
import com.erp.ledger.domain.model.ChartOfAccounts;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic guided creation; no model, free-text classification or guessed defaults.
 * Returns a validated chart snapshot; the persistence adapter must serialize simultaneous
 * allocations and save the new account atomically.
 */
public final class AccountCreationGuide {
    public enum Nature {
        RESOURCE, OBLIGATION, OWNERS_INTEREST, EARNED_INCOME, SPENT_COST, UNSURE
    }

    public enum Detail {
        CURRENT, NON_CURRENT, DIRECT_COST, OPERATING_COST, NONE, UNSURE
    }

    public record Choice<T>(T value, String label) {}
    public record Question<T>(String prompt, List<Choice<T>> choices) {
        public Question {
            choices = List.copyOf(choices);
        }
    }

    public record Classification(Nature nature, Detail detail) {}

    /** A configurable destination and safe allocation range for one classification. */
    public record Rule(String parentCode, AccountType type, int firstCode, int lastCode, int step) {
        public Rule {
            if (parentCode == null || parentCode.isBlank()) {
                throw new IllegalArgumentException("Parent code is required");
            }
            Objects.requireNonNull(type, "Account type is required");
            if (firstCode < 0 || lastCode < firstCode || step <= 0) {
                throw new IllegalArgumentException("Invalid numbering range");
            }
        }
    }

    public record Request(String id, String name, Nature nature, Detail detail) {}
    public record Result(Account account, ChartOfAccounts chart) {}

    private final Map<Classification, Rule> rules;

    public AccountCreationGuide(Map<Classification, Rule> rules) {
        this.rules = Map.copyOf(rules);
    }

    public Question<Nature> firstQuestion() {
        return new Question<>("What does this account track?", List.of(
                new Choice<>(Nature.RESOURCE, "Something the business owns, controls or is owed"),
                new Choice<>(Nature.OBLIGATION, "A debt or obligation the business must settle"),
                new Choice<>(Nature.OWNERS_INTEREST, "Owners' contributions, withdrawals or accumulated profit"),
                new Choice<>(Nature.EARNED_INCOME, "Income earned by providing goods or services"),
                new Choice<>(Nature.SPENT_COST, "A cost incurred in running the business or making sales"),
                new Choice<>(Nature.UNSURE, "I'm unsure, or it is another kind of accounting item")
        ));
    }

    public Optional<Question<Detail>> followUp(Nature nature) {
        Objects.requireNonNull(nature, "Answer is required");
        return switch (nature) {
            case RESOURCE -> Optional.of(new Question<>(
                    "Is it normally used, sold or collected during the operating cycle or within a year, or held for long-term use?", List.of(
                    new Choice<>(Detail.CURRENT, "Short-term resource, e.g. bank, inventory or customer receivables"),
                    new Choice<>(Detail.NON_CURRENT, "Long-term resource, e.g. equipment or buildings"),
                    new Choice<>(Detail.UNSURE, "Unsure or a special case"))));
            case OBLIGATION -> Optional.of(new Question<>(
                    "Is it normally settled during the operating cycle or within a year, or is it long-term financing the company can defer?", List.of(
                    new Choice<>(Detail.CURRENT, "Short-term obligation, e.g. a supplier bill"),
                    new Choice<>(Detail.NON_CURRENT, "Long-term obligation, e.g. a long-term loan"),
                    new Choice<>(Detail.UNSURE, "Unsure or a special case"))));
            case SPENT_COST -> Optional.of(new Question<>(
                    "What kind of cost is it?", List.of(
                    new Choice<>(Detail.DIRECT_COST, "Cost of producing goods or services sold"),
                    new Choice<>(Detail.OPERATING_COST, "Operating cost, e.g. rent, office supplies or utilities"),
                    new Choice<>(Detail.UNSURE, "Unsure, interest, tax or another special cost"))));
            case OWNERS_INTEREST, EARNED_INCOME, UNSURE -> Optional.empty();
        };
    }

    public Result create(ChartOfAccounts chart, Request request) {
        Objects.requireNonNull(chart, "Chart is required");
        Objects.requireNonNull(request, "Request is required");
        Objects.requireNonNull(request.nature(), "First answer is required");
        if (request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Account name is required");
        }
        String name = request.name().strip();
        var followUp = followUp(request.nature());
        if (request.nature() == Nature.UNSURE || request.detail() == Detail.UNSURE) {
            throw new IllegalArgumentException("Uncertain classification requires accountant review");
        }
        if (followUp.isPresent()) {
            if (followUp.get().choices().stream().noneMatch(c -> c.value() == request.detail())) {
                throw new IllegalArgumentException("A matching follow-up answer is required");
            }
        } else if (request.detail() != Detail.NONE) {
            throw new IllegalArgumentException("Unexpected follow-up answer");
        }

        var rule = rules.get(new Classification(request.nature(), request.detail()));
        if (rule == null) {
            throw new IllegalArgumentException("No configured rule for this classification; accountant review required");
        }
        var parent = chart.findByCode(rule.parentCode()).orElseThrow(
                () -> new IllegalArgumentException("Configured account group is missing"));
        if (!parent.active() || parent.kind() != AccountKind.SUMMARY || parent.type() != rule.type()) {
            throw new IllegalArgumentException("Configured account group is not an active matching summary account");
        }
        if (chart.childrenOf(parent.id()).stream().anyMatch(
                account -> account.name().strip().equalsIgnoreCase(name))) {
            throw new IllegalArgumentException("An account with this name already exists in the group");
        }

        String code = nextFreeCode(chart, rule);
        var account = new Account(request.id(), code, name, rule.type(), parent.id(), AccountKind.POSTING, true);
        return new Result(account, chart.withAccount(account));
    }

    private String nextFreeCode(ChartOfAccounts chart, Rule rule) {
        for (long code = rule.firstCode(); code <= rule.lastCode(); code += rule.step()) {
            String candidate = Long.toString(code);
            if (chart.findByCode(candidate).isEmpty()) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("No available account code in the configured group");
    }
}
