package com.erp.ledger.adapter.out.bootstrap;

import com.erp.ledger.domain.model.Account;
import com.erp.ledger.domain.model.AccountKind;
import com.erp.ledger.domain.model.AccountType;
import com.erp.ledger.domain.model.ChartOfAccounts;

import java.util.List;

import static com.erp.ledger.domain.model.AccountType.*;

/**
 * Example, configurable five-range chart; not a jurisdiction-specific standard.
 * Seed ids happen to equal account codes. The domain does not require this.
 */
public final class StarterChartOfAccounts {
    private StarterChartOfAccounts() {}

    public static ChartOfAccounts create() {
        return new ChartOfAccounts(List.of(
            summary("1000", "Assets", ASSET, null),
            summary("1100", "Current Assets", ASSET, "1000"),
            posting("1110", "Cash on Hand", ASSET, "1100"),
            posting("1120", "Bank", ASSET, "1100"),
            posting("1130", "Accounts Receivable", ASSET, "1100"),
            posting("1140", "Inventory", ASSET, "1100"),
            posting("1150", "Prepayments", ASSET, "1100"),
            summary("1500", "Non-current Assets", ASSET, "1000"),
            posting("1510", "Equipment", ASSET, "1500"),
            posting("1520", "Buildings", ASSET, "1500"),
            summary("2000", "Liabilities", LIABILITY, null),
            summary("2100", "Current Liabilities", LIABILITY, "2000"),
            posting("2110", "Accounts Payable", LIABILITY, "2100"),
            posting("2120", "Accrued Expenses", LIABILITY, "2100"),
            posting("2130", "Taxes Payable", LIABILITY, "2100"),
            summary("2500", "Non-current Liabilities", LIABILITY, "2000"),
            posting("2510", "Long-term Loans", LIABILITY, "2500"),
            summary("3000", "Equity", EQUITY, null),
            posting("3100", "Capital", EQUITY, "3000"),
            posting("3200", "Retained Earnings", EQUITY, "3000"),
            summary("4000", "Revenue", REVENUE, null),
            posting("4100", "Sales", REVENUE, "4000"),
            posting("4200", "Service Revenue", REVENUE, "4000"),
            summary("5000", "Expenses", EXPENSE, null),
            posting("5100", "Cost of Goods Sold", EXPENSE, "5000"),
            summary("5200", "Operating Expenses", EXPENSE, "5000"),
            posting("5210", "Salaries", EXPENSE, "5200"),
            posting("5220", "Rent", EXPENSE, "5200"),
            posting("5230", "Utilities", EXPENSE, "5200"),
            posting("5240", "Depreciation Expense", EXPENSE, "5200"),
            posting("5250", "Office Expenses", EXPENSE, "5200")
        ));
    }

    private static Account summary(String code, String name, AccountType type, String parentId) {
        return new Account(code, code, name, type, parentId, AccountKind.SUMMARY, true);
    }

    private static Account posting(String code, String name, AccountType type, String parentId) {
        return new Account(code, code, name, type, parentId, AccountKind.POSTING, true);
    }
}
