package com.quanlyphongtro.entity;

import com.quanlyphongtro.enums.Role;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(
    name = "rental_contract_signatures",
    uniqueConstraints = {
      @UniqueConstraint(columnNames = {"contract_version_id", "signer_role"}),
      @UniqueConstraint(columnNames = {"contract_version_id", "signer_account_id"})
    })
public class RentalContractSignature extends BaseEntity {
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "contract_version_id", nullable = false, updatable = false)
  private RentalContractVersion contractVersion;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "signer_account_id", nullable = false, updatable = false)
  private Account signer;

  @Column(name = "signer_name", nullable = false, length = 120, updatable = false)
  private String signerName;

  @Column(name = "signer_email", nullable = false, length = 254, updatable = false)
  private String signerEmail;

  @Enumerated(EnumType.STRING)
  @Column(name = "signer_role", nullable = false, length = 20, updatable = false)
  private Role signerRole;

  @Column(name = "signed_at", nullable = false, updatable = false)
  private Instant signedAt;

  @Column(name = "reauthenticated_at", nullable = false, updatable = false)
  private Instant reauthenticatedAt;

  @Column(name = "content_sha256", nullable = false, length = 64, updatable = false)
  private String contentSha256;

  @Column(name = "authentication_method", nullable = false, length = 30, updatable = false)
  private String authenticationMethod;

  @Column(name = "confirmation_text", nullable = false, length = 255, updatable = false)
  private String confirmationText;
}
