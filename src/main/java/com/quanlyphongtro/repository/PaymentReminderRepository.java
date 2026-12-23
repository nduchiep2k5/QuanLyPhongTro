package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.PaymentReminder;
import com.quanlyphongtro.enums.PaymentReminderEmailStatus;
import com.quanlyphongtro.enums.PaymentReminderMilestone;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface PaymentReminderRepository extends JpaRepository<PaymentReminder, Long> {
  Optional<PaymentReminder> findByBillingStatementIdAndMilestone(
      Long statementId, PaymentReminderMilestone milestone);

  List<PaymentReminder> findByBillingStatementIdAndEmailStatusInOrderByCreatedAtAsc(
      Long statementId, Collection<PaymentReminderEmailStatus> statuses);

  List<PaymentReminder> findByTenantIdOrderByCreatedAtDesc(Long tenantId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from PaymentReminder r where r.id=:id")
  Optional<PaymentReminder> lockById(@Param("id") Long id);
}
