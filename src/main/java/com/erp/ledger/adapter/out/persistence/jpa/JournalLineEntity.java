package com.erp.ledger.adapter.out.persistence.jpa;

import com.erp.ledger.domain.model.JournalEntryLine;
import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "ledger_journal_line")
public class JournalLineEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "entry_id", nullable = false) private JournalEntryEntity entry;
    @Column(name = "line_number", nullable = false) private int lineNumber;
    @Column(name = "account_id", nullable = false) private String accountId;
    @Column(nullable = false, columnDefinition = "numeric") private BigDecimal debit;
    @Column(nullable = false, columnDefinition = "numeric") private BigDecimal credit;

    protected JournalLineEntity() {}

    JournalLineEntity(JournalEntryEntity entry, int lineNumber, JournalEntryLine line) {
        this.entry = entry;
        this.lineNumber = lineNumber;
        this.accountId = line.accountId();
        this.debit = line.debit();
        this.credit = line.credit();
    }

    JournalEntryLine toDomain() { return new JournalEntryLine(accountId, debit, credit); }
}
