package com.erp.ledger.domain.model;

import java.time.LocalDate;
import java.util.Objects;

/** Inclusive posting-date boundaries. */
public record AccountingPeriod(String id, LocalDate startDate, LocalDate endDate, PeriodStatus status) {
    public AccountingPeriod {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Period id is required");
        }
        Objects.requireNonNull(startDate, "Start date is required");
        Objects.requireNonNull(endDate, "End date is required");
        Objects.requireNonNull(status, "Period status is required");
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Period end must not precede its start");
        }
    }

    public boolean contains(LocalDate date) {
        Objects.requireNonNull(date, "Posting date is required");
        return !date.isBefore(startDate) && !date.isAfter(endDate);
    }

    public AccountingPeriod close() {
        return new AccountingPeriod(id, startDate, endDate, PeriodStatus.CLOSED);
    }
}
