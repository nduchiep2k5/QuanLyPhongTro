package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "bank_transfers")
public class BankTransfer extends BaseEntity {
  private Long ownerId;
  private Long tenantId;
  private Long accountId;
  private Long depositId;
  private Long statementId;
  @Column(precision = 14, scale = 2)
  private BigDecimal amount;
  private String reference;
  private Instant reportedAt;
  private Instant confirmedAt;
  private Long confirmedBy;
  private String bankReference;
}
