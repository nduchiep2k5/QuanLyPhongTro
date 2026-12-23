package com.quanlyphongtro.entity;

import com.quanlyphongtro.enums.BillingStatementStatus;
import com.quanlyphongtro.enums.PaymentMethod;
import com.quanlyphongtro.enums.WaterBillingMethod;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(
    name = "billing_statements",
    uniqueConstraints =
        @UniqueConstraint(
            name = "ux_billing_statement_period",
            columnNames = {"tenancy_id", "period_start"}))
public class BillingStatement extends BaseEntity {
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(nullable = false)
  private Tenancy tenancy;

  @Column(nullable = false)
  private LocalDate periodStart;

  private LocalDate meterPeriod;

  private boolean advanceBilling;
  private boolean closingUtilities;
  private LocalDate requestedDueDate;

  @Column(nullable = false, precision = 14, scale = 3)
  private BigDecimal electricityStart;

  @Column(nullable = false, precision = 14, scale = 3)
  private BigDecimal electricityEnd;

  @Column(nullable = false, precision = 14, scale = 3)
  private BigDecimal waterStart;

  @Column(nullable = false, precision = 14, scale = 3)
  private BigDecimal waterEnd;

  @Column(nullable = false)
  private int waterPersonCount;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private BillingStatementStatus status;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private WaterBillingMethod waterBillingMethod;

  @Column(precision = 14, scale = 2)
  private BigDecimal rentUnitPrice;

  @Column(precision = 14, scale = 2)
  private BigDecimal rentAmount;

  @Column(precision = 14, scale = 2)
  private BigDecimal electricityUnitPrice;

  @Column(precision = 14, scale = 2)
  private BigDecimal electricityAmount;

  @Column(precision = 14, scale = 2)
  private BigDecimal waterUnitPrice;

  @Column(precision = 14, scale = 2)
  private BigDecimal waterAmount;

  @Column(precision = 14, scale = 2)
  private BigDecimal serviceFeeUnitPrice;

  @Column(precision = 14, scale = 2)
  private BigDecimal serviceFeeAmount;

  @Column(precision = 14, scale = 2)
  private BigDecimal totalAmount;

  private LocalDate dueDate;

  private Instant issuedAt;

  private Instant paidAt;

  @Column(precision = 14, scale = 2)
  private BigDecimal paidAmount;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private PaymentMethod paymentMethod;

  @ManyToOne(fetch = FetchType.LAZY)
  private Account receivedBy;
}
