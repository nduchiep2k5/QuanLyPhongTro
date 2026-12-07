package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.BillingStatement;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface BillingStatementRepository extends JpaRepository<BillingStatement, Long> {
  boolean existsByTenancyIdAndPeriodStart(Long tenancyId, java.time.LocalDate periodStart);

  boolean existsByTenancyIdAndPeriodStartAndIdNot(
      Long tenancyId, java.time.LocalDate periodStart, Long statementId);

  List<BillingStatement> findByTenancyRoomLandlordIdOrderByPeriodStartDescCreatedAtDesc(Long id);

  List<BillingStatement> findByTenancyTenantIdAndStatusOrderByPeriodStartDescCreatedAtDesc(
      Long tenantId, com.quanlyphongtro.enums.BillingStatementStatus status);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select b from BillingStatement b where b.id=:id")
  Optional<BillingStatement> lockById(@Param("id") Long id);

  @Query("select b.tenancy.id from BillingStatement b where b.id=:id")
  Optional<Long> tenancyIdFor(@Param("id") Long id);
}
