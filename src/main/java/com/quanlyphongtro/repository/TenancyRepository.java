package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface TenancyRepository extends JpaRepository<Tenancy, Long> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from Tenancy t where t.id=:id")
  Optional<Tenancy> lockById(@Param("id") Long id);

  List<Tenancy> findByRoomLandlordIdOrderByCreatedAtDesc(Long id);

  List<Tenancy> findByRoomLandlordIdAndStatusOrderByCreatedAtDesc(Long id, TenancyStatus status);

  List<Tenancy> findByTenantIdOrderByCreatedAtDesc(Long id);

  List<Tenancy> findByStatusAndContractEndDateBetween(
      TenancyStatus status, java.time.LocalDate start, java.time.LocalDate end);

  Optional<Tenancy> findByRequestId(Long id);

  boolean existsByRoomIdAndStatusIn(Long id, Collection<TenancyStatus> statuses);

  @Query("select t.actualStartDate from Tenancy t where t.actualStartDate between :from and :to")
  List<LocalDate> moveInDates(@Param("from") LocalDate from, @Param("to") LocalDate to);

  @Query("select t.room.id from Tenancy t where t.id=:id")
  Optional<Long> roomIdFor(@Param("id") Long id);
}
