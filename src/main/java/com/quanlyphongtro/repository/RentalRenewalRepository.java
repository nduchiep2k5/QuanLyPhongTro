package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.RentalRenewal;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RentalRenewalRepository extends JpaRepository<RentalRenewal, Long> {
  List<RentalRenewal> findByTenancyIdOrderByIdDesc(Long tenancyId);
  java.util.Optional<RentalRenewal> findFirstByTenancyIdAndStateOrderByStartsOnDesc(
      Long tenancyId, RentalRenewal.State state);
}
