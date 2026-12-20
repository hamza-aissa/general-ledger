package com.erp.ledger.application.service;

import com.erp.ledger.application.port.in.LedgerReportingUseCase;
import com.erp.ledger.application.port.out.LedgerStore;
import com.erp.ledger.domain.model.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Computes a consistent read-only view of the ledger from one storage snapshot. */
public final class LedgerReportingService implements LedgerReportingUseCase {
    private final LedgerStore store;

    public LedgerReportingService(LedgerStore store) {
        this.store = Objects.requireNonNull(store);
    }

    @Override
    public TrialBalance trialBalance(ReportRange range) {
        Objects.requireNonNull(range, "Report range is required");
        return store.inTransaction(session -> {
            var chart = session.chart();
            var currency = session.currency();
            var zero = LedgerBalance.zero(currency);
            var direct = new HashMap<String, LedgerBalance>();
            for (var posting : session.postings()) {
                var entry = posting.entry();
                if (entry.postingDate().isAfter(range.to())) continue;
                requireCurrency(currency, entry);
                boolean opening = entry.postingDate().isBefore(range.from());
                for (var line : entry.lines()) {
                    Account account = historicalAccount(chart, line.accountId());
                    direct.compute(account.id(), (id, previous) -> {
                        var balance = previous == null ? zero : previous;
                        return opening ? balance.addOpening(line) : balance.addMovement(line);
                    });
                }
            }

            // Walk the chart from each root. Summary balances aggregate descendants,
            // but report totals must use posting balances once and only once.
            var all = new HashMap<String, LedgerBalance>(direct);
            for (var account : chart.accounts()) {
                var balance = direct.get(account.id());
                if (balance == null) continue;
                String parentId = account.parentId();
                while (parentId != null) {
                    Account parent = chart.findById(parentId).orElseThrow();
                    all.merge(parent.id(), balance, LedgerBalance::plus);
                    parentId = parent.parentId();
                }
            }

            var rows = new ArrayList<TrialBalanceRow>();
            record Node(Account account, int depth) {}
            var stack = new java.util.ArrayDeque<Node>();
            var roots = sorted(chart.roots());
            for (int i = roots.size() - 1; i >= 0; i--) stack.push(new Node(roots.get(i), 0));
            while (!stack.isEmpty()) {
                var node = stack.pop();
                var account = node.account();
                rows.add(new TrialBalanceRow(account, node.depth(), all.getOrDefault(account.id(), zero)));
                var children = sorted(chart.childrenOf(account.id()));
                for (int i = children.size() - 1; i >= 0; i--) {
                    stack.push(new Node(children.get(i), node.depth() + 1));
                }
            }
            return new TrialBalance(range, currency, rows, totals(rows, currency));
        });
    }

    @Override
    public List<PostedJournalEntry> journal(ReportRange range) {
        Objects.requireNonNull(range, "Report range is required");
        return store.inTransaction(session -> session.postings().stream()
                .filter(posting -> range.contains(posting.entry().postingDate()))
                .sorted(Comparator.comparing((PostedJournalEntry posting) -> posting.entry().postingDate())
                        .thenComparing(posting -> posting.entry().id()))
                .toList());
    }

    @Override
    public GeneralLedger generalLedger(String accountId, ReportRange range) {
        Objects.requireNonNull(range, "Report range is required");
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("Account id is required");
        }
        return store.inTransaction(session -> {
            var chart = session.chart();
            var account = chart.findById(accountId).orElseThrow(
                    () -> new IllegalArgumentException("Unknown account: " + accountId));
            var currency = session.currency();
            Set<String> included = descendantPostingIds(chart, account);
            var balance = LedgerBalance.zero(currency);
            // Sort by posting date, then id; line order within an entry is preserved.
            var postings = session.postings().stream()
                    .filter(p -> !p.entry().postingDate().isAfter(range.to()))
                    .sorted(Comparator.comparing((PostedJournalEntry p) -> p.entry().postingDate())
                            .thenComparing(p -> p.entry().id())).toList();

            // First calculate every opening movement, including those from closed periods.
            for (var posting : postings) {
                var entry = posting.entry();
                requireCurrency(currency, entry);
                if (!entry.postingDate().isBefore(range.from())) continue;
                for (var line : entry.lines()) {
                    historicalAccount(chart, line.accountId());
                    if (included.contains(line.accountId())) balance = balance.addOpening(line);
                }
            }

            var movements = new ArrayList<Movement>();
            var running = balance.openingBalance();
            for (var posting : postings) {
                var entry = posting.entry();
                if (!range.contains(entry.postingDate())) continue;
                for (int i = 0; i < entry.lines().size(); i++) {
                    var line = entry.lines().get(i);
                    var lineAccount = historicalAccount(chart, line.accountId());
                    if (!included.contains(line.accountId())) continue;
                    balance = balance.addMovement(line);
                    running = running.add(line.debit()).subtract(line.credit());
                    movements.add(new Movement(entry.id(), posting.requestId(), posting.sourceModule(),
                            entry.postingDate(), entry.reference(), entry.description(), posting.reversalOf(),
                            i + 1, lineAccount.id(), lineAccount.code(), line.debit(), line.credit(), running));
                }
            }
            return new GeneralLedger(range, currency, account, balance, movements);
        });
    }

    private static TrialBalanceTotals totals(List<TrialBalanceRow> rows, LedgerCurrency currency) {
        BigDecimal od = currency.normalize(BigDecimal.ZERO), oc = od, pd = od, pc = od, cd = od, cc = od;
        for (var row : rows) {
            if (row.account().kind() != AccountKind.POSTING) continue;
            var balance = row.balance();
            var opening = balance.openingBalance();
            var closing = balance.closingBalance();
            if (opening.signum() >= 0) od = od.add(opening); else oc = oc.subtract(opening);
            if (closing.signum() >= 0) cd = cd.add(closing); else cc = cc.subtract(closing);
            pd = pd.add(balance.periodDebits());
            pc = pc.add(balance.periodCredits());
        }
        return new TrialBalanceTotals(od, oc, pd, pc, cd, cc);
    }

    private static List<Account> sorted(List<Account> accounts) {
        return accounts.stream().sorted(Comparator.comparing(Account::code)).toList();
    }

    private static Account historicalAccount(ChartOfAccounts chart, String id) {
        var account = chart.findById(id).orElseThrow(
                () -> new IllegalStateException("Posted entry references a missing account: " + id));
        if (account.kind() != AccountKind.POSTING) {
            throw new IllegalStateException("Posted entry references a summary account: " + id);
        }
        // Inactive accounts remain visible in historical reports.
        return account;
    }

    private static void requireCurrency(LedgerCurrency currency, JournalEntry entry) {
        if (!currency.equals(entry.currency())) {
            throw new IllegalStateException("Mixed-currency posting in ledger: " + entry.id());
        }
    }

    private static Set<String> descendantPostingIds(ChartOfAccounts chart, Account account) {
        var ids = new HashSet<String>();
        var stack = new java.util.ArrayDeque<Account>();
        stack.push(account);
        while (!stack.isEmpty()) {
            var next = stack.pop();
            if (next.kind() == AccountKind.POSTING) ids.add(next.id());
            else chart.childrenOf(next.id()).forEach(stack::push);
        }
        return Set.copyOf(ids);
    }
}
