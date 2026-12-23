package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "deposit_events")
public class DepositEvent extends BaseEntity {
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  private RentalDeposit deposit;

  @ManyToOne(fetch = FetchType.LAZY)
  private Account actor;

  private String kind;
  @Column(length = 1500) private String detail;
  @Column(precision = 18, scale = 2) private BigDecimal amount;
  @Column(unique = true) private String reference;
  private Instant expiresAt;
  @Column(unique = true) private String resultFor;
  private String transactionNo;
  private String responseCode;
  private String transactionStatus;
}
