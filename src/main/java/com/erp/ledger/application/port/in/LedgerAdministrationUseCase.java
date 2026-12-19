package com.erp.ledger.application.port.in;

import com.erp.ledger.application.service.AccountCreationGuide.*;
import com.erp.ledger.domain.model.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LedgerAdministrationUseCase {
    record CreateAccount(String name, Nature nature, Detail detail) {}
    record CreatePeriod(String id, LocalDate startDate, LocalDate endDate, PeriodStatus status) {}

    LedgerCurrency currency();
    List<Account> accounts();
    Question<Nature> firstQuestion();
    Optional<Question<Detail>> followUp(Nature nature);
    Account createAccount(CreateAccount request);
    List<AccountingPeriod> periods();
    AccountingPeriod addPeriod(CreatePeriod request);
    List<AccountingPeriod> addMonthlyPeriods(int year, PeriodStatus initialStatus);
    AccountingPeriod closePeriod(String id);
    Optional<PostedJournalEntry> posting(String id);
}
