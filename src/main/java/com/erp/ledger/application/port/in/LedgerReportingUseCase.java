package com.erp.ledger.application.port.in;

import com.erp.ledger.domain.model.Account;
import com.erp.ledger.domain.model.LedgerBalance;
import com.erp.ledger.domain.model.LedgerCurrency;
import com.erp.ledger.domain.model.ReportRange;
import com.erp.ledger.domain.model.PostedJournalEntry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Read-only reports derived from posted journal entries. */
public interface LedgerReportingUseCase {
    TrialBalance trialBalance(ReportRange range);
    GeneralLedger generalLedger(String accountId, ReportRange range);
    List<PostedJournalEntry> journal(ReportRange range);

    record TrialBalanceRow(Account account, int depth, LedgerBalance balance) {}

    /** Totals exclude summary rows. Debit and credit balances are reported separately. */
    record TrialBalanceTotals(
            BigDecimal openingDebit, BigDecimal openingCredit,
            BigDecimal periodDebits, BigDecimal periodCredits,
            BigDecimal closingDebit, BigDecimal closingCredit
    ) {
        public boolean isBalanced() {
            return openingDebit.compareTo(openingCredit) == 0
                    && periodDebits.compareTo(periodCredits) == 0
                    && closingDebit.compareTo(closingCredit) == 0;
        }
    }

    record TrialBalance(ReportRange range, LedgerCurrency currency,
                        List<TrialBalanceRow> rows, TrialBalanceTotals totals) {
        public TrialBalance {
            Objects.requireNonNull(range);
            Objects.requireNonNull(currency);
            rows = List.copyOf(rows);
            Objects.requireNonNull(totals);
        }
    }

    /** A source line, not a synthetic summary; lineNumber counts from 1 in its entry. */
    record Movement(String entryId, String requestId, String sourceModule, LocalDate postingDate,
                    String reference, String description, String reversalOf, int lineNumber,
                    String accountId, String accountCode, BigDecimal debit, BigDecimal credit,
                    BigDecimal runningBalance) {}

    record GeneralLedger(ReportRange range, LedgerCurrency currency, Account account,
                         LedgerBalance balance, List<Movement> movements) {
        public GeneralLedger {
            Objects.requireNonNull(range);
            Objects.requireNonNull(currency);
            Objects.requireNonNull(account);
            Objects.requireNonNull(balance);
            movements = List.copyOf(movements);
        }
    }
}
