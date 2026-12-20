package com.erp.ledger.adapter.out.persistence.jpa;

import com.erp.ledger.adapter.out.bootstrap.StarterChartOfAccounts;
import com.erp.ledger.adapter.in.tenant.CompanyScope;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.domain.model.*;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.function.Function;

/** PostgreSQL adapter. A singleton settings row per company serializes that company’s operations across app instances. */
@Repository
public class JpaLedgerStore implements LedgerStore {
    private final LedgerSettingsRepository settings;
    private final AccountRepository accounts;
    private final PeriodRepository periods;
    private final JournalEntryRepository journal;
    private final EntityManager entityManager;
    private final TransactionTemplate transactions;

    public JpaLedgerStore(LedgerSettingsRepository settings, AccountRepository accounts, PeriodRepository periods,
                          JournalEntryRepository journal, EntityManager entityManager,
                          PlatformTransactionManager transactionManager) {
        this.settings = settings;
        this.accounts = accounts;
        this.periods = periods;
        this.journal = journal;
        this.entityManager = entityManager;
        this.transactions = new TransactionTemplate(transactionManager);
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** Called during explicit company provisioning under the same lock. Never reseeds an initialized chart. */
    public void initialize(LedgerCurrency currency) {
        transactions.executeWithoutResult(status -> {
            selectCompanySchema();
            var locked = lock();
            if (locked.currencyCode() == null) {
                locked.initializeCurrency(currency.code());
                for (var account : StarterChartOfAccounts.create().accounts()) {
                    entityManager.persist(new AccountEntity(account));
                }
                entityManager.flush();
            } else if (!locked.currencyCode().equals(currency.code())) {
                throw new IllegalStateException("Configured currency differs from the persisted ledger currency");
            }
        });
    }

    @Override
    public <T> T inTransaction(Function<Session, T> operation) {
        Objects.requireNonNull(operation);
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Nested ledger transactions are not supported");
        }
        return transactions.execute(status -> {
            selectCompanySchema();
            var locked = lock();
            if (locked.currencyCode() == null) throw new IllegalStateException("Ledger not initialized");
            var session = new JpaSession(LedgerCurrency.of(locked.currencyCode()));
            try {
                T result = operation.apply(session);
                entityManager.flush();
                return result;
            } finally {
                session.close();
            }
        });
    }

    /** SET LOCAL via set_config(..., true) runs on the transaction's JDBC connection.
     * The pool restores search_path automatically on commit/rollback. No public fallback.
     */
    private void selectCompanySchema() {
        String schema = CompanyScope.schema();
        Object table = entityManager.createNativeQuery("select cast(to_regclass(:name) as text)")
                .setParameter("name", schema + ".ledger_settings").getSingleResult();
        if (table == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Company ledger not initialized");
        }
        entityManager.createNativeQuery("select set_config('search_path', :schema, true)")
                .setParameter("schema", schema).getSingleResult();
    }

    private LedgerSettingsEntity lock() {
        return settings.lockLedger().orElseThrow(() -> new IllegalStateException("Ledger settings row missing"));
    }

    private final class JpaSession implements Session {
        private final LedgerCurrency currency;
        private final Thread owner = Thread.currentThread();
        private boolean active = true;

        private JpaSession(LedgerCurrency currency) { this.currency = currency; }
        private void check() {
            if (!active || Thread.currentThread() != owner) throw new IllegalStateException("Ledger transaction expired");
        }
        private void close() { active = false; }

        @Override public LedgerCurrency currency() { check(); return currency; }
        @Override public ChartOfAccounts chart() {
            check();
            return new ChartOfAccounts(accounts.findAll().stream().map(AccountEntity::toDomain).toList());
        }
        @Override public AccountingCalendar calendar() {
            check();
            return new AccountingCalendar(periods.findAll().stream().map(PeriodEntity::toDomain).toList());
        }
        @Override public Optional<PostedJournalEntry> findByRequestId(String requestId) {
            check(); return journal.findByRequestId(requestId).map(JournalEntryEntity::toDomain);
        }
        @Override public Optional<PostedJournalEntry> findByEntryId(String entryId) {
            check(); return journal.findById(entryId).map(JournalEntryEntity::toDomain);
        }
        @Override public Optional<PostedJournalEntry> findReversalOf(String originalEntryId) {
            check(); return journal.findByReversalOf(originalEntryId).map(JournalEntryEntity::toDomain);
        }
        @Override public List<PostedJournalEntry> postings() {
            check(); return journal.findAllWithLines().stream().map(JournalEntryEntity::toDomain).toList();
        }
        @Override public void insert(PostedJournalEntry posting) {
            check(); Objects.requireNonNull(posting);
            if (!currency.equals(posting.entry().currency())) throw new IllegalArgumentException("Wrong ledger currency");
            if (findByRequestId(posting.requestId()).isPresent()) throw new IllegalArgumentException("Duplicate request id");
            if (findByEntryId(posting.entry().id()).isPresent()) throw new IllegalArgumentException("Duplicate entry id");
            if (posting.isReversal()) {
                var original = findByEntryId(posting.reversalOf()).orElseThrow(
                        () -> new IllegalArgumentException("Original posting does not exist"));
                if (original.isReversal() || findReversalOf(original.entry().id()).isPresent()) {
                    throw new IllegalArgumentException("Original cannot be reversed again");
                }
            }
            entityManager.persist(new JournalEntryEntity(posting));
            entityManager.flush();
        }

        @Override public void replaceChart(ChartOfAccounts replacement) {
            check(); Objects.requireNonNull(replacement);
            var previous = chart();
            for (var existing : previous.accounts()) {
                if (!replacement.findById(existing.id()).filter(existing::equals).isPresent()) {
                    throw new IllegalArgumentException("Existing accounts cannot be modified or removed by this interface");
                }
            }
            for (var account : replacement.accounts()) {
                if (previous.findById(account.id()).isEmpty()) entityManager.persist(new AccountEntity(account));
            }
            entityManager.flush();
        }

        @Override public void replaceCalendar(AccountingCalendar replacement) {
            check(); Objects.requireNonNull(replacement);
            var remaining = new HashMap<String, AccountingPeriod>();
            replacement.periods().forEach(p -> remaining.put(p.id(), p));
            for (var entity : periods.findAll()) {
                var existing = entity.toDomain();
                var next = remaining.remove(existing.id());
                if (next == null || !existing.startDate().equals(next.startDate()) || !existing.endDate().equals(next.endDate())
                        || (existing.status() == PeriodStatus.CLOSED && next.status() == PeriodStatus.OPEN)) {
                    throw new IllegalArgumentException("Existing periods cannot be removed, resized or reopened");
                }
                if (next.status() == PeriodStatus.CLOSED) entity.close();
            }
            for (var period : remaining.values()) entityManager.persist(new PeriodEntity(period));
            entityManager.flush();
        }
    }
}
