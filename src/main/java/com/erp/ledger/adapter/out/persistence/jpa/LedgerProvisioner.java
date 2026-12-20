package com.erp.ledger.adapter.out.persistence.jpa;

import com.erp.ledger.adapter.in.tenant.CompanyScope;
import com.erp.ledger.domain.model.LedgerCurrency;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;

/** Flyway records migration history independently for every company schema. */
@Service
public class LedgerProvisioner {
    private final DataSource dataSource;
    private final JpaLedgerStore store;
    private final LedgerCurrency currency;

    public LedgerProvisioner(DataSource dataSource, JpaLedgerStore store,
                             @Value("${ledger.currency}") String code) {
        this.dataSource = dataSource;
        this.store = store;
        this.currency = LedgerCurrency.of(code);
    }

    public void initialize() {
        String schema = CompanyScope.schema();
        Flyway.configure()
                .dataSource(dataSource)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("classpath:db/migration")
                .createSchemas(true)
                .load()
                .migrate();
        store.initialize(currency);
    }
}
