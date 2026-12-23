package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(
    name = "rental_contract_versions",
    uniqueConstraints = @UniqueConstraint(columnNames = {"contract_id", "version_number"}))
public class RentalContractVersion extends BaseEntity {
  private java.time.LocalDate termEndDate;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(nullable = false)
  private RentalContract contract;

  @Column(name = "version_number", nullable = false, updatable = false)
  private int versionNumber;

  @Column(nullable = false, columnDefinition = "text", updatable = false)
  private String content;

  @Column(name = "content_sha256", nullable = false, length = 64, updatable = false)
  private String contentSha256;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(nullable = false, updatable = false)
  private Account createdBy;
}
