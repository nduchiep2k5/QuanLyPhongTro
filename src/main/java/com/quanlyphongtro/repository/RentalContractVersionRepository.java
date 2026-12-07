package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.RentalContractVersion;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RentalContractVersionRepository extends JpaRepository<RentalContractVersion, Long> {
  Optional<RentalContractVersion> findByContractIdAndVersionNumber(Long contractId, int versionNumber);

  List<RentalContractVersion> findByContractIdOrderByVersionNumberDesc(Long contractId);
}
