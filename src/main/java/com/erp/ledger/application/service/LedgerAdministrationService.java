package com.erp.ledger.application.service;

import com.erp.ledger.application.port.in.LedgerAdministrationUseCase;
import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.domain.model.*;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Administration operations use the same storage transaction boundary as posting. */
public final class LedgerAdministrationService implements LedgerAdministrationUseCase {
    private final LedgerStore store;
    private final AccountCreationGuide guide;
    private final Supplier<String> accountIdGenerator;

    public LedgerAdministrationService(LedgerStore store, AccountCreationGuide guide, Supplier<String> accountIdGenerator) {
        this.store = Objects.requireNonNull(store);
        this.guide = Objects.requireNonNull(guide);
        this.accountIdGenerator = Objects.requireNonNull(accountIdGenerator);
    }
    @Override public LedgerCurrency currency() { return store.inTransaction(LedgerStore.Session::currency); }
    @Override public List<Account> accounts() { return store.inTransaction(s -> s.chart().accounts()); }
    @Override public AccountCreationGuide.Question<AccountCreationGuide.Nature> firstQuestion() {
        return guide.firstQuestion();
    }
    @Override public Optional<AccountCreationGuide.Question<AccountCreationGuide.Detail>> followUp(AccountCreationGuide.Nature nature) {
        return guide.followUp(nature);
    }
    @Override public Account createAccount(CreateAccount request) {
        Objects.requireNonNull(request);
        return store.inTransaction(session -> {
            var result = guide.create(session.chart(), new AccountCreationGuide.Request(
                    accountIdGenerator.get(), request.name(), request.nature(), request.detail()));
            session.replaceChart(result.chart());
            return result.account();
        });
    }
    @Override public List<AccountingPeriod> periods() {
        return store.inTransaction(s -> s.calendar().periods());
    }
    @Override public AccountingPeriod addPeriod(CreatePeriod request) {
        Objects.requireNonNull(request);
        var period = new AccountingPeriod(request.id(), request.startDate(), request.endDate(), request.status());
        return store.inTransaction(s -> {
            s.replaceCalendar(s.calendar().withPeriod(period));
            return period;
        });
    }
    @Override public List<AccountingPeriod> addMonthlyPeriods(int year, PeriodStatus initialStatus) {
        var additions = AccountingCalendar.monthly(year, initialStatus).periods();
        return store.inTransaction(s -> {
            var calendar = s.calendar();
            for (var period : additions) calendar = calendar.withPeriod(period);
            s.replaceCalendar(calendar);
            return additions;
        });
    }
    @Override public AccountingPeriod closePeriod(String id) {
        return store.inTransaction(s -> {
            var calendar = s.calendar().closePeriod(id);
            s.replaceCalendar(calendar);
            return calendar.periods().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
        });
    }
    @Override public Optional<PostedJournalEntry> posting(String id) {
        return store.inTransaction(s -> s.findByEntryId(id));
    }
}
