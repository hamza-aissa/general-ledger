package com.erp.ledger.adapter.out.persistence.jpa;

import jakarta.persistence.*;

@Entity
@Table(name = "ledger_settings")
public class LedgerSettingsEntity {
    @Id private Integer id;
    @Column(name = "currency_code", length = 3, unique = true)
    private String currencyCode;

    protected LedgerSettingsEntity() {}
    String currencyCode() { return currencyCode; }
    void initializeCurrency(String code) {
        if (currencyCode != null && !currencyCode.equals(code)) {
            throw new IllegalStateException("Database ledger currency cannot be changed");
        }
        currencyCode = code;
    }
}
