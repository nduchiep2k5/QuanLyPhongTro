package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.BankReceipt;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface BankReceiptRepository extends JpaRepository<BankReceipt, Long> {
  boolean existsByProviderKey(String key);
  List<BankReceipt> findByOwnerIdOrderByIdDesc(Long id);
}
