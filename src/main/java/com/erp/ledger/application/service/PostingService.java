package com.erp.ledger.application.service;

import com.erp.ledger.application.exception.IdempotencyConflictException;
import com.erp.ledger.application.port.in.PostJournalEntryUseCase;
import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.domain.model.JournalEntry;
import com.erp.ledger.domain.model.JournalEntryLine;
import com.erp.ledger.domain.model.PostedJournalEntry;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/** Coordinates existing domain rules through ports, without database dependencies. */
public final class PostingService implements PostJournalEntryUseCase {
    private final LedgerStore store;
    private final Supplier<String> entryIdGenerator;

    public PostingService(LedgerStore store, Supplier<String> entryIdGenerator) {
        this.store = Objects.requireNonNull(store);
        this.entryIdGenerator = Objects.requireNonNull(entryIdGenerator);
    }

    @Override
    public Result post(Command command) {
        Objects.requireNonNull(command, "Posting command is required");
        return store.inTransaction(session -> {
            var previous = session.findByRequestId(command.requestId());
            if (previous.isPresent()) {
                var original = previous.get();
                if (!samePayload(command, original)) {
                    throw new IdempotencyConflictException(command.requestId());
                }
                // A successful retry returns the original result even after period closure.
                return new Result(original, true);
            }

            if (!session.currency().equals(command.currency())) {
                throw new IllegalArgumentException("Posting currency must match ledger currency: " + session.currency().code());
            }
            var entry = new JournalEntry(entryIdGenerator.get(), command.postingDate(),
                    command.reference(), command.description(), command.currency(), command.lines());
            session.chart().validatePosting(entry);
            var period = session.calendar().requireOpenPeriod(entry.postingDate());
            var posting = new PostedJournalEntry(command.requestId(), command.sourceModule(), period.id(), entry);
            session.insert(posting);
            return new Result(posting, false);
        });
    }

    private static boolean samePayload(Command command, PostedJournalEntry existing) {
        var entry = existing.entry();
        return !existing.isReversal()
                && Objects.equals(command.sourceModule(), existing.sourceModule())
                && Objects.equals(command.reference(), entry.reference())
                && Objects.equals(command.description(), entry.description())
                && command.postingDate().equals(entry.postingDate())
                && command.currency().equals(entry.currency())
                && sameLines(command.lines(), entry.lines());
    }

    /** Monetary equality ignores scale (1000, 1000.0, 1000.00); line order is preserved. */
    private static boolean sameLines(List<JournalEntryLine> left, List<JournalEntryLine> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            var a = left.get(i);
            var b = right.get(i);
            if (!a.accountId().equals(b.accountId()) || a.debit().compareTo(b.debit()) != 0
                    || a.credit().compareTo(b.credit()) != 0) {
                return false;
            }
        }
        return true;
    }
}
