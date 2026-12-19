package com.erp.ledger;

import com.erp.ledger.adapter.out.bootstrap.StarterAccountCreationRules;
import com.erp.ledger.adapter.out.persistence.jpa.JpaLedgerStore;
import com.erp.ledger.application.port.in.*;
import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.application.service.*;
import com.erp.ledger.domain.model.LedgerCurrency;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.util.UUID;

@SpringBootApplication
public class LedgerApplication {
    public static void main(String[] args) {
        SpringApplication.run(LedgerApplication.class, args);
    }

    @Bean PostJournalEntryUseCase posting(LedgerStore store) {
        return new PostingService(store, () -> UUID.randomUUID().toString());
    }
    @Bean ReverseJournalEntryUseCase reversal(LedgerStore store) {
        return new ReversalService(store, () -> UUID.randomUUID().toString());
    }
    @Bean LedgerReportingUseCase reports(LedgerStore store) {
        return new LedgerReportingService(store);
    }
    @Bean LedgerAdministrationUseCase administration(LedgerStore store) {
        return new LedgerAdministrationService(store, StarterAccountCreationRules.create(),
                () -> UUID.randomUUID().toString());
    }
    @Bean ApplicationRunner initializeLedger(JpaLedgerStore store, @Value("${ledger.currency}") String code) {
        return args -> store.initialize(LedgerCurrency.of(code));
    }
}
