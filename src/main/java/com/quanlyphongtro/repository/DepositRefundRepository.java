package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.DepositRefund;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface DepositRefundRepository extends JpaRepository<DepositRefund, Long> {
  Optional<DepositRefund> findByDepositIdAndStateIn(Long depositId, Collection<DepositRefund.State> states);
  List<DepositRefund> findByDepositIdOrderByIdDesc(Long depositId);

  @Query("select r.deposit.id from DepositRefund r where r.id = :id")
  Optional<Long> depositIdFor(@Param("id") Long id);
}
