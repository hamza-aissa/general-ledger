package com.erp.ledger.adapter.out.persistence.jpa;

import com.erp.ledger.domain.model.*;
import jakarta.persistence.*;

@Entity
@Table(name = "ledger_account")
public class AccountEntity {
    @Id private String id;
    @Column(nullable = false, unique = true) private String code;
    @Column(nullable = false) private String name;
    @Enumerated(EnumType.STRING) @Column(name = "account_type", length = 30, nullable = false) private AccountType type;
    @Enumerated(EnumType.STRING) @Column(name = "account_kind", length = 30, nullable = false) private AccountKind kind;
    @Column(name = "parent_id") private String parentId;
    @Column(nullable = false) private boolean active;

    protected AccountEntity() {}

    AccountEntity(Account account) {
        id = account.id();
        code = account.code();
        name = account.name();
        type = account.type();
        kind = account.kind();
        parentId = account.parentId();
        active = account.active();
    }

    Account toDomain() { return new Account(id, code, name, type, parentId, kind, active); }
}
