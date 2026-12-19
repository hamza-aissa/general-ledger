package com.erp.ledger.adapter.out.persistence.jpa;
import org.springframework.data.jpa.repository.JpaRepository;
public interface AccountRepository extends JpaRepository<AccountEntity, String> {}
