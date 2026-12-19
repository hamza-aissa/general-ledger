package com.erp.ledger.domain.model;

import java.util.Objects;

/** An immutable posting receipt, persisted together with all its journal lines. */
public record PostedJournalEntry(
        String requestId,
        String sourceModule,
        String periodId,
        JournalEntry entry,
        String reversalOf
) {
    public PostedJournalEntry {
        if (requestId == null || requestId.isBlank()) {
            throw new IllegalArgumentException("Request id is required");
        }
        if (periodId == null || periodId.isBlank()) {
            throw new IllegalArgumentException("Period id is required");
        }
        Objects.requireNonNull(entry, "Journal entry is required");
        if (reversalOf != null && (reversalOf.isBlank() || reversalOf.equals(entry.id()))) {
            throw new IllegalArgumentException("Reversal must reference a different original entry");
        }
    }

    public PostedJournalEntry(String requestId, String sourceModule, String periodId, JournalEntry entry) {
        this(requestId, sourceModule, periodId, entry, null);
    }

    public boolean isReversal() {
        return reversalOf != null;
    }
}
