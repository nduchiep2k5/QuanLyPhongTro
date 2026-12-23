package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.VnPayPaymentAttempt;
import com.quanlyphongtro.enums.VnPayAttemptStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface VnPayPaymentAttemptRepository extends JpaRepository<VnPayPaymentAttempt, Long> {
  Optional<VnPayPaymentAttempt> findByReference(String reference);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from VnPayPaymentAttempt p where p.id=:id")
  Optional<VnPayPaymentAttempt> lockById(@Param("id") Long id);

  Optional<VnPayPaymentAttempt> findTopByStatementIdAndStatusOrderByCreatedAtDesc(
      Long statementId, VnPayAttemptStatus status);

  List<VnPayPaymentAttempt> findByStatementIdOrderByCreatedAtDesc(Long statementId);
}
