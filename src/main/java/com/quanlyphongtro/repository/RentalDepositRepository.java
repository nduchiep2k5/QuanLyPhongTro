package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.RentalDeposit;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface RentalDepositRepository extends JpaRepository<RentalDeposit, Long> {
  Optional<RentalDeposit> findByRequestId(Long id);
  Optional<RentalDeposit> findByTenancyId(Long id);
  List<RentalDeposit> findByRoomLandlordIdOrderByIdDesc(Long id);
  List<RentalDeposit> findByRequestTenantIdOrderByIdDesc(Long id);

  @Query("select d.room.id from RentalDeposit d where d.id = :id")
  Optional<Long> roomIdFor(Long id);

  @Query("""
      select d.id from RentalDeposit d where
      (d.status = 'PENDING_PAYMENT' and (d.dueAt <= :now or (d.reminded = false and d.dueAt <= :soon)))
      or (d.status = 'PAID' and d.holdUntil <= :now and d.tenancy.status = 'PENDING_MOVE_IN')
      """)
  List<Long> due(Instant now, Instant soon);
}
