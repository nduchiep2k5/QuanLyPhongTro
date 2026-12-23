package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "bank_receipts")
public class BankReceipt extends BaseEntity {
  private Long transferId;
  private Long ownerId;
  private String providerKey;
  @Column(precision = 14, scale = 2)
  private BigDecimal amount;
  private String outcome;
  private String resolution;
  private Instant resolvedAt;
}
