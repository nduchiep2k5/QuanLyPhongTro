package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.RentalContractSignature;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RentalContractSignatureRepository extends JpaRepository<RentalContractSignature, Long> {
  List<RentalContractSignature> findByContractVersionIdOrderBySignedAtAsc(Long contractVersionId);

  boolean existsByContractVersionIdAndSignerRole(Long contractVersionId, com.quanlyphongtro.enums.Role signerRole);
}
