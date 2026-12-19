package com.erp.ledger.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.erp.ledger.domain.model.PeriodStatus.*;

final class AccountingCalendarChecks {
    record Check(String name, Runnable test) {}

    static List<Check> cases() {
        return List.of(
            new Check("custom fiscal period and inclusive boundaries", () -> {
                var period = period("P1", "2026-12-15", "2027-01-14", OPEN);
                var calendar = new AccountingCalendar(List.of(period));
                require(calendar.requireOpenPeriod(date("2026-12-15")).equals(period), "Start date excluded");
                require(calendar.requireOpenPeriod(date("2027-01-14")).equals(period), "End date excluded");
            }),
            new Check("monthly default template includes leap day", () -> {
                var calendar = AccountingCalendar.monthly(2028, OPEN);
                require(calendar.periods().size() == 12, "Expected 12 periods");
                require(calendar.requireOpenPeriod(date("2028-02-29")).id().equals("2028-02"), "Wrong February");
            }),
            new Check("monthly initial closed status is respected", () ->
                rejects(() -> AccountingCalendar.monthly(2026, CLOSED).requireOpenPeriod(date("2026-12-19")))),
            new Check("period end cannot precede start", () ->
                rejects(() -> period("P1", "2026-12-31", "2026-12-01", OPEN))),
            new Check("overlapping inclusive periods rejected", () ->
                rejects(() -> new AccountingCalendar(List.of(period("P1", "2026-12-01", "2026-12-15", OPEN),
                        period("P2", "2026-12-15", "2026-12-31", OPEN))))),
            new Check("adjacent periods allowed in unsorted input", () -> {
                var calendar = new AccountingCalendar(List.of(period("P2", "2026-12-16", "2026-12-31", OPEN),
                        period("P1", "2026-12-01", "2026-12-15", OPEN)));
                require(calendar.periods().getFirst().id().equals("P1"), "Not chronological");
            }),
            new Check("duplicate period ids rejected", () ->
                rejects(() -> new AccountingCalendar(List.of(period("P1", "2026-10-01", "2026-10-31", OPEN),
                        period("P1", "2026-11-01", "2026-11-30", OPEN))))),
            new Check("gap cannot receive postings", () -> {
                var calendar = new AccountingCalendar(List.of(period("P1", "2026-10-01", "2026-10-31", OPEN),
                        period("P3", "2026-12-01", "2026-12-31", OPEN)));
                rejects(() -> calendar.requireOpenPeriod(date("2026-11-15")));
            }),
            new Check("closing an accounting period prevents further posting", () -> {
                var open = AccountingCalendar.monthly(2026, OPEN);
                var closed = open.closePeriod("2026-12");
                rejects(() -> closed.validatePosting(entry(date("2026-12-19"))));
                open.validatePosting(entry(date("2026-12-19")));
            }),
            new Check("unknown accounting period cannot be closed", () ->
                rejects(() -> AccountingCalendar.monthly(2026, OPEN).closePeriod("missing"))),
            new Check("custom period can be added to calendar", () -> {
                var calendar = new AccountingCalendar(List.of());
                var updated = calendar.withPeriod(period("custom", "2026-12-01", "2027-01-15", OPEN));
                require(calendar.periods().isEmpty(), "Original calendar changed");
                updated.validatePosting(entry(date("2027-01-01")));
            })
        );
    }

    public static void main(String[] args) {
        for (var check : cases()) {
            check.test().run();
            System.out.println("PASS: " + check.name());
        }
        System.out.printf("%d accounting-calendar checks passed.%n", cases().size());
    }

    private static LocalDate date(String date) { return LocalDate.parse(date); }
    private static AccountingPeriod period(String id, String start, String end, PeriodStatus status) {
        return new AccountingPeriod(id, date(start), date(end), status);
    }
    private static JournalEntry entry(LocalDate date) {
        return new JournalEntry("entry", date, "ref", "Test", LedgerCurrency.of("EUR"), List.of(
                JournalEntryLine.debit("1510", BigDecimal.ONE), JournalEntryLine.credit("1120", BigDecimal.ONE)));
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Invalid period or posting accepted");
    }
}
