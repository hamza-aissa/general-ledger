package com.erp.ledger.domain.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** An immutable, validated snapshot of a single chart of accounts. */
public final class ChartOfAccounts {
    private final Map<String, Account> byId;
    private final Map<String, Account> byCode;

    public ChartOfAccounts(List<Account> accounts) {
        Objects.requireNonNull(accounts, "Accounts are required");
        var ids = new LinkedHashMap<String, Account>();
        var codes = new LinkedHashMap<String, Account>();
        for (Account account : accounts) {
            Objects.requireNonNull(account, "Account is required");
            if (ids.putIfAbsent(account.id(), account) != null) {
                throw new IllegalArgumentException("Duplicate account id: " + account.id());
            }
            if (codes.putIfAbsent(account.code(), account) != null) {
                throw new IllegalArgumentException("Duplicate account code: " + account.code());
            }
        }
        for (Account account : ids.values()) {
            if (account.parentId() != null) {
                var parent = ids.get(account.parentId());
                if (parent == null) {
                    throw new IllegalArgumentException("Missing parent: " + account.parentId());
                }
                if (parent.kind() != AccountKind.SUMMARY) {
                    throw new IllegalArgumentException("Only summary accounts can have children");
                }
                if (parent.type() != account.type()) {
                    throw new IllegalArgumentException("Parent and child account types must match");
                }
            }
        }
        // Following each parent chain detects cycles even when there is no root.
        for (Account account : ids.values()) {
            var visited = new HashSet<String>();
            Account current = account;
            while (current != null) {
                if (!visited.add(current.id())) {
                    throw new IllegalArgumentException("Account hierarchy contains a cycle");
                }
                current = current.parentId() == null ? null : ids.get(current.parentId());
            }
        }
        byId = java.util.Collections.unmodifiableMap(ids);
        byCode = java.util.Collections.unmodifiableMap(codes);
    }

    public List<Account> accounts() {
        return List.copyOf(byId.values());
    }

    public Optional<Account> findByCode(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    public Optional<Account> findById(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    public List<Account> roots() {
        return byId.values().stream().filter(a -> a.parentId() == null).toList();
    }

    public List<Account> childrenOf(String parentId) {
        Objects.requireNonNull(parentId, "Parent id is required");
        return byId.values().stream().filter(a -> parentId.equals(a.parentId())).toList();
    }

    public Account requirePostableAccount(String id) {
        Account account = findById(id).orElseThrow(
                () -> new IllegalArgumentException("Unknown account: " + id));
        if (!account.acceptsPostings()) {
            throw new IllegalArgumentException("Account does not accept postings: " + account.code());
        }
        return account;
    }

    /** Validates account references, not accounting periods or durable storage. */
    public void validatePosting(JournalEntry entry) {
        Objects.requireNonNull(entry, "Journal entry is required");
        entry.lines().forEach(line -> requirePostableAccount(line.accountId()));
    }

    /** Returns a new validated snapshot, leaving the old chart unchanged. */
    public ChartOfAccounts withAccount(Account account) {
        var updated = new ArrayList<>(accounts());
        updated.add(account);
        return new ChartOfAccounts(updated);
    }
}
