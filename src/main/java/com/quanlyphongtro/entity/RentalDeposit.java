package com.quanlyphongtro.entity;

import com.quanlyphongtro.enums.*;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "rental_deposits")
public class RentalDeposit extends BaseEntity {
  @OneToOne(fetch = FetchType.LAZY, optional = false)
  private RentalRequest request;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  private Room room;

  @OneToOne(fetch = FetchType.LAZY)
  private Tenancy tenancy;

  @Embedded private DepositTerms terms;
  @Enumerated(EnumType.STRING) private DepositStatus status;
  @Enumerated(EnumType.STRING) private PaymentMethod method;
  private Instant dueAt;
  private Instant paidAt;
  private Instant holdUntil;
  private Instant closedAt;
  private boolean reminded;

  @Column(precision = 14, scale = 2) private BigDecimal amount;
  @Column(precision = 14, scale = 2, nullable = false) private BigDecimal topUp = BigDecimal.ZERO;
  @Column(precision = 14, scale = 2) private BigDecimal refunded = BigDecimal.ZERO;
  @Column(precision = 14, scale = 2) private BigDecimal deducted = BigDecimal.ZERO;
  @Column(precision = 18, scale = 2) private BigDecimal excess = BigDecimal.ZERO;
  @Column(precision = 18, scale = 2) private BigDecimal excessReturned = BigDecimal.ZERO;

  public BigDecimal balance() {
    return paidAt == null ? BigDecimal.ZERO : amount.add(topUp).subtract(refunded).subtract(deducted);
  }

  public BigDecimal outstandingExcess() {
    return excess.subtract(excessReturned);
  }
}
