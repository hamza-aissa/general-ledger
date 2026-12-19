package com.erp.ledger.adapter.out.persistence.jpa;

import com.erp.ledger.domain.model.*;
import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "ledger_period")
public class PeriodEntity {
    @Id private String id;
    @Column(name = "start_date", nullable = false) private LocalDate startDate;
    @Column(name = "end_date", nullable = false) private LocalDate endDate;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PeriodStatus status;

    protected PeriodEntity() {}

    PeriodEntity(AccountingPeriod period) {
        id = period.id();
        startDate = period.startDate();
        endDate = period.endDate();
        status = period.status();
    }
    AccountingPeriod toDomain() { return new AccountingPeriod(id, startDate, endDate, status); }
    void close() { status = PeriodStatus.CLOSED; }
}
