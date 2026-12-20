package com.erp.ledger.adapter.in.tenant;

import java.util.UUID;

/** Request-bound company context. No implicit/default tenant. */
public final class CompanyScope {
    private static final ThreadLocal<UUID> COMPANY = new ThreadLocal<>();
    private CompanyScope() {}

    public static AutoCloseable enter(UUID company) {
        if (company == null || COMPANY.get() != null) {
            throw new IllegalStateException("Invalid or nested company scope");
        }
        COMPANY.set(company);
        return COMPANY::remove;
    }

    public static String schema() {
        UUID company = COMPANY.get();
        if (company == null) throw new IllegalStateException("Company context required");
        return "ledger_" + company.toString().replace("-", "");
    }
}
