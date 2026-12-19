package com.erp.ledger.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * A balanced, immutable journal entry for the direct-posting workflow.
 * Constructing one checks intrinsic accounting rules; it is not a durable
 * posting until account and period validation and atomic persistence occur.
 */

public record JournalEntry(
        String id,
        LocalDate postingDate,
        String reference,
        String description,
        LedgerCurrency currency,
        List<JournalEntryLine> lines
) {
    public JournalEntry {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Entry identifier is required");
        }
        Objects.requireNonNull(postingDate, "Posting date is required");
        Objects.requireNonNull(currency, "Entry currency is required");
        lines = List.copyOf(Objects.requireNonNull(lines, "Journal lines are required")).stream()
                .map(line -> new JournalEntryLine(line.accountId(), currency.normalize(line.debit()),
                        currency.normalize(line.credit())))
                .toList();

        if (lines.size() < 2) {
            throw new IllegalArgumentException("A journal entry needs at least two lines");
        }
        if (sumDebits(lines).compareTo(sumCredits(lines)) != 0) {
            throw new IllegalArgumentException("Total debit must equal total credit");
        }
    }

    /** Construct a balanced full reversal; no amounts are supplied by the caller. */
    public JournalEntry reversedAs(String reversalId, LocalDate date, String reason) {
        Objects.requireNonNull(date, "Reversal date is required");
        if (date.isBefore(postingDate)) {
            throw new IllegalArgumentException("Reversal date cannot precede original posting date");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Reversal reason is required");
        }
        return new JournalEntry(reversalId, date, reference, reason, currency, lines.stream()
                .map(line -> new JournalEntryLine(line.accountId(), line.credit(), line.debit()))
                .toList());
    }

    public BigDecimal totalDebit() {
        return sumDebits(lines);
    }

    public BigDecimal totalCredit() {
        return sumCredits(lines);
    }

    private static BigDecimal sumDebits(List<JournalEntryLine> lines) {
        return lines.stream().map(JournalEntryLine::debit)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal sumCredits(List<JournalEntryLine> lines) {
        return lines.stream().map(JournalEntryLine::credit)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
