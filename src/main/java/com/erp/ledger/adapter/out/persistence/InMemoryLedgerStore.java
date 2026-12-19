package com.erp.ledger.adapter.out.persistence;

import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.domain.model.AccountingCalendar;
import com.erp.ledger.domain.model.ChartOfAccounts;
import com.erp.ledger.domain.model.LedgerCurrency;
import com.erp.ledger.domain.model.PostedJournalEntry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Thread-safe, process-local test adapter.
 * Transactions copy state, publish it only on success and invalidate the session.
 * This is not durable storage and does not coordinate separate processes.
 */
public final class InMemoryLedgerStore implements LedgerStore {
    private State state;
    private boolean activeTransaction;

    private record State(ChartOfAccounts chart, AccountingCalendar calendar, LedgerCurrency currency,
                         Map<String, PostedJournalEntry> byRequest) {}

    public InMemoryLedgerStore(ChartOfAccounts chart, AccountingCalendar calendar, LedgerCurrency currency) {
        state = new State(Objects.requireNonNull(chart), Objects.requireNonNull(calendar), Objects.requireNonNull(currency), Map.of());
    }

    @Override
    public synchronized <T> T inTransaction(Function<Session, T> operation) {
        Objects.requireNonNull(operation);
        if (activeTransaction) {
            throw new IllegalStateException("Nested ledger transactions are not supported");
        }
        activeTransaction = true;
        var session = new MemorySession(state);
        try {
            T result = operation.apply(session);
            state = session.snapshot();
            return result;
        } finally {
            session.close();
            activeTransaction = false;
        }
    }

    private static final class MemorySession implements Session {
        private ChartOfAccounts chart;
        private AccountingCalendar calendar;
        private final LedgerCurrency currency;
        private final Map<String, PostedJournalEntry> byRequest;
        private boolean open = true;
        private final Thread owner = Thread.currentThread();

        private MemorySession(State state) {
            chart = state.chart();
            calendar = state.calendar();
            currency = state.currency();
            byRequest = new LinkedHashMap<>(state.byRequest());
        }

        private void ensureOpen() {
            if (!open || Thread.currentThread() != owner) {
                throw new IllegalStateException("Ledger session is not active on this thread");
            }
        }

        private State snapshot() {
            ensureOpen();
            return new State(chart, calendar, currency, java.util.Collections.unmodifiableMap(new LinkedHashMap<>(byRequest)));
        }

        private void close() { open = false; }

        @Override public LedgerCurrency currency() { ensureOpen(); return currency; }
        @Override public ChartOfAccounts chart() { ensureOpen(); return chart; }
        @Override public AccountingCalendar calendar() { ensureOpen(); return calendar; }
        @Override public Optional<PostedJournalEntry> findByRequestId(String id) {
            ensureOpen();
            return Optional.ofNullable(byRequest.get(id));
        }
        @Override public Optional<PostedJournalEntry> findByEntryId(String id) {
            ensureOpen();
            return byRequest.values().stream().filter(posting -> posting.entry().id().equals(id)).findFirst();
        }
        @Override public Optional<PostedJournalEntry> findReversalOf(String originalEntryId) {
            ensureOpen();
            Objects.requireNonNull(originalEntryId, "Original entry id is required");
            return byRequest.values().stream()
                    .filter(posting -> originalEntryId.equals(posting.reversalOf())).findFirst();
        }
        @Override public List<PostedJournalEntry> postings() {
            ensureOpen();
            return List.copyOf(byRequest.values());
        }
        @Override public void insert(PostedJournalEntry posting) {
            ensureOpen();
            Objects.requireNonNull(posting);
            if (!currency.equals(posting.entry().currency())) {
                throw new IllegalArgumentException("Posting currency must match ledger currency");
            }
            if (byRequest.containsKey(posting.requestId())) {
                throw new IllegalArgumentException("Duplicate request id: " + posting.requestId());
            }
            if (findByEntryId(posting.entry().id()).isPresent()) {
                throw new IllegalArgumentException("Duplicate journal entry id: " + posting.entry().id());
            }
            if (posting.isReversal()) {
                var original = findByEntryId(posting.reversalOf()).orElseThrow(
                        () -> new IllegalArgumentException("Original posting does not exist"));
                if (original.isReversal()) {
                    throw new IllegalArgumentException("A reversal cannot itself be reversed");
                }
                if (findReversalOf(posting.reversalOf()).isPresent()) {
                    throw new IllegalArgumentException("Original posting already reversed");
                }
            }
            byRequest.put(posting.requestId(), posting);
        }
        @Override public void replaceChart(ChartOfAccounts value) {
            ensureOpen();
            chart = Objects.requireNonNull(value);
        }
        @Override public void replaceCalendar(AccountingCalendar value) {
            ensureOpen();
            calendar = Objects.requireNonNull(value);
        }
    }
}
