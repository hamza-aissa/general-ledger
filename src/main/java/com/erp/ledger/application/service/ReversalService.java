package com.erp.ledger.application.service;

import com.erp.ledger.application.exception.IdempotencyConflictException;
import com.erp.ledger.application.port.in.ReverseJournalEntryUseCase;
import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.domain.model.PostedJournalEntry;

import java.util.Objects;
import java.util.function.Supplier;

/** Create one full, traceable reversal for an original posting within a transaction. */
public final class ReversalService implements ReverseJournalEntryUseCase {
    private final LedgerStore store;
    private final Supplier<String> entryIdGenerator;

    public ReversalService(LedgerStore store, Supplier<String> entryIdGenerator) {
        this.store = Objects.requireNonNull(store);
        this.entryIdGenerator = Objects.requireNonNull(entryIdGenerator);
    }

    @Override
    public Result reverse(Command command) {
        Objects.requireNonNull(command, "Reversal command is required");
        return store.inTransaction(session -> {
            var priorRequest = session.findByRequestId(command.requestId());
            if (priorRequest.isPresent()) {
                var existing = priorRequest.get();
                if (!samePayload(command, existing)) {
                    throw new IdempotencyConflictException(command.requestId());
                }
                return new Result(existing, true);
            }

            var original = session.findByEntryId(command.originalEntryId()).orElseThrow(
                    () -> new IllegalArgumentException("Original posting not found: " + command.originalEntryId()));
            if (original.isReversal()) {
                throw new IllegalArgumentException("A reversal cannot itself be reversed; create a new correction");
            }
            if (session.findReversalOf(original.entry().id()).isPresent()) {
                throw new IllegalArgumentException("Original posting already has a reversal");
            }

            var reversal = original.entry().reversedAs(entryIdGenerator.get(),
                    command.postingDate(), command.reason());
            if (!session.currency().equals(reversal.currency())) {
                throw new IllegalArgumentException("Original posting currency must match ledger currency");
            }
            session.chart().validatePosting(reversal);
            var period = session.calendar().requireOpenPeriod(reversal.postingDate());

            var posting = new PostedJournalEntry(command.requestId(), command.sourceModule(),
                    period.id(), reversal, original.entry().id());
            session.insert(posting);
            return new Result(posting, false);
        });
    }

    private static boolean samePayload(Command command, PostedJournalEntry existing) {
        return existing.isReversal()
                && command.originalEntryId().equals(existing.reversalOf())
                && Objects.equals(command.sourceModule(), existing.sourceModule())
                && command.postingDate().equals(existing.entry().postingDate())
                && command.reason().equals(existing.entry().description());
    }
}
