package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.RentalContract;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RentalContractRepository extends JpaRepository<RentalContract, Long> {
  Optional<RentalContract> findByTenancyId(Long tenancyId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select c from RentalContract c where c.tenancy.id=:tenancyId")
  Optional<RentalContract> lockByTenancyId(@Param("tenancyId") Long tenancyId);
}
