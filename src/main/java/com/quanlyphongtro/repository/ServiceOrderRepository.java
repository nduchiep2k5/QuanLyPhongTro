package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.ServiceOrder;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface ServiceOrderRepository extends JpaRepository<ServiceOrder, Long> {
  @Query("select o.ownerId from ServiceOrder o where o.reference=:ref")
  Optional<Long> ownerFor(String ref);
  Optional<ServiceOrder> findByReference(String reference);
  boolean existsByTransactionNo(String transactionNo);
  boolean existsByOwnerIdAndStateAndExpiresAtAfter(Long id, String state, Instant now);
  List<ServiceOrder> findByOwnerIdOrderByIdDesc(Long id);
  List<ServiceOrder> findAllByOrderByIdDesc();
}
