package com.erp.ledger.domain.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;

/** Immutable, non-overlapping periods for one ledger. Gaps cannot receive postings. */
public final class AccountingCalendar {
    private final List<AccountingPeriod> periods;

    public AccountingCalendar(List<AccountingPeriod> periods) {
        Objects.requireNonNull(periods, "Periods are required");
        this.periods = periods.stream().map(Objects::requireNonNull)
                .sorted(Comparator.comparing(AccountingPeriod::startDate)).toList();
        var ids = new HashSet<String>();
        AccountingPeriod previous = null;
        for (var period : this.periods) {
            if (!ids.add(period.id())) {
                throw new IllegalArgumentException("Duplicate period id: " + period.id());
            }
            if (previous != null && !period.startDate().isAfter(previous.endDate())) {
                throw new IllegalArgumentException("Accounting periods must not overlap");
            }
            previous = period;
        }
    }

    /** Convenience template. Initial status is explicitly selected by the caller. */
    public static AccountingCalendar monthly(int year, PeriodStatus initialStatus) {
        Objects.requireNonNull(initialStatus, "Initial period status is required");
        return new AccountingCalendar(IntStream.rangeClosed(1, 12)
                .mapToObj(month -> YearMonth.of(year, month))
                .map(month -> new AccountingPeriod(month.toString(), month.atDay(1),
                        month.atEndOfMonth(), initialStatus))
                .toList());
    }

    public List<AccountingPeriod> periods() {
        return periods;
    }

    public Optional<AccountingPeriod> periodFor(LocalDate date) {
        Objects.requireNonNull(date, "Posting date is required");
        return periods.stream().filter(period -> period.contains(date)).findFirst();
    }

    public AccountingPeriod requireOpenPeriod(LocalDate date) {
        var period = periodFor(date).orElseThrow(
                () -> new IllegalArgumentException("No accounting period covers " + date));
        if (period.status() != PeriodStatus.OPEN) {
            throw new IllegalArgumentException("Accounting period is closed: " + period.id());
        }
        return period;
    }

    public void validatePosting(JournalEntry entry) {
        requireOpenPeriod(Objects.requireNonNull(entry, "Entry is required").postingDate());
    }

    public AccountingCalendar withPeriod(AccountingPeriod period) {
        var updated = new ArrayList<>(periods);
        updated.add(Objects.requireNonNull(period, "Period is required"));
        return new AccountingCalendar(updated);
    }

    public AccountingCalendar closePeriod(String id) {
        if (periods.stream().noneMatch(period -> period.id().equals(id))) {
            throw new IllegalArgumentException("Unknown accounting period: " + id);
        }
        return new AccountingCalendar(periods.stream()
                .map(period -> period.id().equals(id) ? period.close() : period).toList());
    }
}
