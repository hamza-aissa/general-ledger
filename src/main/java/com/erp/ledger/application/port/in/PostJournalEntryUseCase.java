package com.erp.ledger.application.port.in;

import com.erp.ledger.domain.model.JournalEntryLine;
import com.erp.ledger.domain.model.LedgerCurrency;
import com.erp.ledger.domain.model.PostedJournalEntry;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** The contract exposed to an API, an ERP module or another inbound adapter. */
public interface PostJournalEntryUseCase {
    Result post(Command command);

    record Command(
            String requestId,
            String sourceModule,
            String reference,
            String description,
            LocalDate postingDate,
            LedgerCurrency currency,
            List<JournalEntryLine> lines
    ) {
        public Command {
            if (requestId == null || requestId.isBlank()) {
                throw new IllegalArgumentException("Request id is required");
            }
            Objects.requireNonNull(postingDate, "Posting date is required");
            Objects.requireNonNull(currency, "Posting currency is required");
            lines = List.copyOf(Objects.requireNonNull(lines, "Journal lines are required"));
        }
    }

    record Result(PostedJournalEntry posting, boolean replayed) {
        public Result {
            Objects.requireNonNull(posting, "Posting is required");
        }
    }
}
