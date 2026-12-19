package com.erp.ledger.adapter.out.bootstrap;

import com.erp.ledger.application.service.AccountCreationGuide;
import com.erp.ledger.application.service.AccountCreationGuide.Classification;
import com.erp.ledger.application.service.AccountCreationGuide.Rule;

import java.util.Map;
import static com.erp.ledger.application.service.AccountCreationGuide.Nature.*;
import static com.erp.ledger.application.service.AccountCreationGuide.Detail.*;
import static com.erp.ledger.domain.model.AccountType.*;

/** Rules for the optional starter chart only. No jurisdiction-specific compliance claim. */
public final class StarterAccountCreationRules {
    private StarterAccountCreationRules() {}

    public static AccountCreationGuide create() {
        return new AccountCreationGuide(Map.of(
            new Classification(RESOURCE, CURRENT), new Rule("1100", ASSET, 1110, 1490, 10),
            new Classification(RESOURCE, NON_CURRENT), new Rule("1500", ASSET, 1510, 1990, 10),
            new Classification(OBLIGATION, CURRENT), new Rule("2100", LIABILITY, 2110, 2490, 10),
            new Classification(OBLIGATION, NON_CURRENT), new Rule("2500", LIABILITY, 2510, 2990, 10),
            new Classification(OWNERS_INTEREST, NONE), new Rule("3000", EQUITY, 3100, 3990, 10),
            new Classification(EARNED_INCOME, NONE), new Rule("4000", REVENUE, 4100, 4990, 10),
            new Classification(SPENT_COST, DIRECT_COST), new Rule("5000", EXPENSE, 5100, 5190, 10),
            new Classification(SPENT_COST, OPERATING_COST), new Rule("5200", EXPENSE, 5210, 5990, 10)
        ));
    }
}
