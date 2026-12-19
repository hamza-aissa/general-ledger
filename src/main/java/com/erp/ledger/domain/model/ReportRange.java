package com.erp.ledger.domain.model;

import java.time.LocalDate;
import java.util.Objects;

/** Inclusive reporting dates; reports may span closed periods or calendar gaps. */
public record ReportRange(LocalDate from, LocalDate to) {
    public ReportRange {
        Objects.requireNonNull(from, "Report start is required");
        Objects.requireNonNull(to, "Report end is required");
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("Report end must not precede its start");
        }
    }

    public boolean contains(LocalDate date) {
        return !date.isBefore(from) && !date.isAfter(to);
    }
}
