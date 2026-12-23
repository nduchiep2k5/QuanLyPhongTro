package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.BankTransfer;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface BankTransferRepository extends JpaRepository<BankTransfer, Long> {
  Optional<BankTransfer> findByDepositId(Long id);
  Optional<BankTransfer> findByStatementId(Long id);
  Optional<BankTransfer> findByReference(String ref);
  List<BankTransfer> findByOwnerIdOrderByIdDesc(Long id);
  List<BankTransfer> findByTenantIdOrderByIdDesc(Long id);
}
