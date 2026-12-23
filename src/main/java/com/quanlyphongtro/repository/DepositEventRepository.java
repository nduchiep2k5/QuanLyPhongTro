package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.DepositEvent;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface DepositEventRepository extends JpaRepository<DepositEvent, Long> {
  List<DepositEvent> findByDepositIdOrderByIdDesc(Long id);
  List<DepositEvent> findByDepositRequestTenantIdAndKindNotOrderByIdDesc(Long tenantId, String kind);
  Optional<DepositEvent> findByReference(String reference);
  boolean existsByTransactionNoAndKindIn(String transactionNo, Collection<String> kinds);
  boolean existsByResultFor(String reference);

  @Query("select e.deposit.id from DepositEvent e where e.reference = :reference")
  Optional<Long> depositIdFor(String reference);

  @Query("""
      select count(e) > 0 from DepositEvent e where e.deposit.id = :id and e.expiresAt > :now
      and not exists (select r.id from DepositEvent r where r.resultFor = e.reference)
      """)
  boolean pending(Long id, Instant now);
}
