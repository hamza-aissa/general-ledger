package com.erp.ledger.application.port.out;

import com.erp.ledger.domain.model.AccountingCalendar;
import com.erp.ledger.domain.model.ChartOfAccounts;
import com.erp.ledger.domain.model.LedgerCurrency;
import com.erp.ledger.domain.model.PostedJournalEntry;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Atomic storage boundary.
 *
 * Implementations must provide serializable behavior for successful operations:
 * lookup, chart/period validation and insertion occur in one transaction;
 * failures roll back all writes. In a database, row locks or serialization
 * retries and unique request/entry/reversal-of constraints must enforce this contract.
 * A Session is valid only inside its transaction and must not escape it.
 */
public interface LedgerStore {
    <T> T inTransaction(Function<Session, T> operation);

    interface Session {
        LedgerCurrency currency();
        ChartOfAccounts chart();
        AccountingCalendar calendar();
        Optional<PostedJournalEntry> findByRequestId(String requestId);
        Optional<PostedJournalEntry> findByEntryId(String entryId);
        Optional<PostedJournalEntry> findReversalOf(String originalEntryId);
        List<PostedJournalEntry> postings();
        void insert(PostedJournalEntry posting);

        // Configuration changes share the same transaction boundary as posting.
        void replaceChart(ChartOfAccounts chart);
        void replaceCalendar(AccountingCalendar calendar);
    }
}
