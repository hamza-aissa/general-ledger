package com.erp.ledger.adapter.out.persistence.jpa;

import com.erp.ledger.domain.model.*;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "ledger_journal")
public class JournalEntryEntity {
    @Id private String id;
    @Column(name = "request_id", nullable = false, unique = true) private String requestId;
    @Column(name = "source_module", columnDefinition = "text") private String sourceModule;
    @Column(name = "period_id", nullable = false) private String periodId;
    @Column(name = "posting_date", nullable = false) private LocalDate postingDate;
    @Column(columnDefinition = "text") private String reference;
    @Column(columnDefinition = "text") private String description;
    @Column(name = "currency_code", length = 3, nullable = false) private String currencyCode;
    @Column(name = "reversal_of", unique = true) private String reversalOf;

    @OneToMany(mappedBy = "entry", cascade = CascadeType.PERSIST)
    @OrderBy("lineNumber ASC")
    private List<JournalLineEntity> lines = new ArrayList<>();

    protected JournalEntryEntity() {}

    JournalEntryEntity(PostedJournalEntry posting) {
        var entry = posting.entry();
        id = entry.id();
        requestId = posting.requestId();
        sourceModule = posting.sourceModule();
        periodId = posting.periodId();
        postingDate = entry.postingDate();
        reference = entry.reference();
        description = entry.description();
        currencyCode = entry.currency().code();
        reversalOf = posting.reversalOf();
        for (int i = 0; i < entry.lines().size(); i++) {
            lines.add(new JournalLineEntity(this, i + 1, entry.lines().get(i)));
        }
    }

    PostedJournalEntry toDomain() {
        return new PostedJournalEntry(requestId, sourceModule, periodId,
                new JournalEntry(id, postingDate, reference, description, LedgerCurrency.of(currencyCode),
                        lines.stream().map(JournalLineEntity::toDomain).toList()), reversalOf);
    }
}
