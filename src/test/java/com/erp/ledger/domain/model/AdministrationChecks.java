package com.erp.ledger.domain.model;

import com.erp.ledger.adapter.out.bootstrap.StarterAccountCreationRules;
import com.erp.ledger.adapter.out.bootstrap.StarterChartOfAccounts;
import com.erp.ledger.adapter.out.persistence.InMemoryLedgerStore;
import com.erp.ledger.application.port.in.LedgerAdministrationUseCase;
import com.erp.ledger.application.service.AccountCreationGuide;
import com.erp.ledger.application.service.LedgerAdministrationService;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

final class AdministrationChecks {
    record Check(String name, Runnable test) {}
    static List<Check> cases() {
        return List.of(
            new Check("guided account creation commits allocated account", () -> {
                var admin = admin();
                var account = admin.createAccount(new LedgerAdministrationUseCase.CreateAccount("Internet expenses",
                        AccountCreationGuide.Nature.SPENT_COST, AccountCreationGuide.Detail.OPERATING_COST));
                require(account.code().equals("5260") && admin.accounts().contains(account), "Account not stored");
            }),
            new Check("invalid guided account creation leaves chart unchanged", () -> {
                var admin = admin();
                rejects(() -> admin.createAccount(new LedgerAdministrationUseCase.CreateAccount("Unknown",
                        AccountCreationGuide.Nature.UNSURE, AccountCreationGuide.Detail.NONE)));
                require(admin.accounts().size() == 31, "Invalid account persisted");
            }),
            new Check("monthly calendar and close use the shared store", () -> {
                var admin = admin();
                admin.addMonthlyPeriods(2026, PeriodStatus.OPEN);
                require(admin.periods().size() == 12, "Missing periods");
                require(admin.closePeriod("2026-12").status() == PeriodStatus.CLOSED, "Period not closed");
            }),
            new Check("monthly allocation rejected atomically against overlapping custom period", () -> {
                var admin = admin();
                admin.addPeriod(new LedgerAdministrationUseCase.CreatePeriod("custom", LocalDate.of(2026, 12, 1),
                        LocalDate.of(2026, 12, 31), PeriodStatus.OPEN));
                rejects(() -> admin.addMonthlyPeriods(2026, PeriodStatus.OPEN));
                require(admin.periods().size() == 1, "Partial calendar persisted");
            })
        );
    }
    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d administration checks passed.%n", cases().size());
    }
    private static LedgerAdministrationService admin() {
        var ids = new AtomicInteger();
        return new LedgerAdministrationService(new InMemoryLedgerStore(StarterChartOfAccounts.create(),
                new AccountingCalendar(List.of()), LedgerCurrency.of("TND")), StarterAccountCreationRules.create(),
                () -> "account-" + ids.incrementAndGet());
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid request accepted");
    }
}
