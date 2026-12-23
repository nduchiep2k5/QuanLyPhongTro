package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.BankTransfer;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface BankTransferRepository extends JpaRepository<BankTransfer, Long> {
  @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from BankTransfer t where t.id=:id")
  Optional<BankTransfer> lock(Long id);

  @Query("select t.id from BankTransfer t where t.reference=:ref")
  Optional<Long> idFor(String ref);

  Optional<BankTransfer> findByDepositId(Long id);
  Optional<BankTransfer> findByStatementId(Long id);
  Optional<BankTransfer> findByReference(String ref);
  List<BankTransfer> findByOwnerIdOrderByIdDesc(Long id);
  List<BankTransfer> findByTenantIdOrderByIdDesc(Long id);
}
