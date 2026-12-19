package com.erp.ledger.adapter.out.persistence.jpa;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface JournalEntryRepository extends JpaRepository<JournalEntryEntity, String> {
    Optional<JournalEntryEntity> findByRequestId(String requestId);
    Optional<JournalEntryEntity> findByReversalOf(String originalEntryId);
    @Query("select distinct j from JournalEntryEntity j left join fetch j.lines")
    List<JournalEntryEntity> findAllWithLines();
}
