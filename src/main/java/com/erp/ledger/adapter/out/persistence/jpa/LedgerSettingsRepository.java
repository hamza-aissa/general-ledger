package com.erp.ledger.adapter.out.persistence.jpa;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface LedgerSettingsRepository extends JpaRepository<LedgerSettingsEntity, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from LedgerSettingsEntity s where s.id = 1")
    Optional<LedgerSettingsEntity> lockLedger();
}
