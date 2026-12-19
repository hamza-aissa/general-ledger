package com.erp.ledger.application.port.in;

import com.erp.ledger.domain.model.PostedJournalEntry;
import java.time.LocalDate;
import java.util.Objects;

/** Full reversal only: clients specify the original, reason and posting date, never amounts. */
public interface ReverseJournalEntryUseCase {
    Result reverse(Command command);

    record Command(String requestId, String originalEntryId, String sourceModule,
                   LocalDate postingDate, String reason) {
        public Command {
            if (requestId == null || requestId.isBlank()) {
                throw new IllegalArgumentException("Request id is required");
            }
            if (originalEntryId == null || originalEntryId.isBlank()) {
                throw new IllegalArgumentException("Original journal entry id is required");
            }
            Objects.requireNonNull(postingDate, "Reversal posting date is required");
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("Reversal reason is required");
            }
        }
    }

    record Result(PostedJournalEntry posting, boolean replayed) {
        public Result {
            Objects.requireNonNull(posting, "Posting is required");
        }
    }
}
