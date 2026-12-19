package com.erp.ledger.domain.model;

import java.util.Objects;

/** A chart of accounts node. Root accounts have no parent. */
public record Account(
        String id,
        String code,
        String name,
        AccountType type,
        String parentId,
        AccountKind kind,
        boolean active
) {
    public Account {
        requireText(id, "Account id");
        requireText(code, "Account code");
        requireText(name, "Account name");
        Objects.requireNonNull(type, "Account type is required");
        Objects.requireNonNull(kind, "Account kind is required");
        if (parentId != null) {
            requireText(parentId, "Parent id");
            if (id.equals(parentId)) {
                throw new IllegalArgumentException("An account cannot parent itself");
            }
        }
    }

    public boolean acceptsPostings() {
        return active && kind == AccountKind.POSTING;
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }
}
