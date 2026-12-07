package com.quanlyphongtro.entity;

import com.quanlyphongtro.enums.VnPayAttemptStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(
    name = "vnpay_payment_attempts",
    uniqueConstraints = @UniqueConstraint(name = "ux_vnpay_payment_reference", columnNames = "reference"))
public class VnPayPaymentAttempt extends BaseEntity {
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "billing_statement_id", nullable = false)
  private BillingStatement statement;

  @Column(nullable = false, length = 100)
  private String reference;

  @Column(nullable = false, precision = 14, scale = 2)
  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 24)
  private VnPayAttemptStatus status;

  @Column(nullable = false)
  private Instant expiresAt;

  private Instant completedAt;

  private Instant ipnProcessedAt;

  @Column(length = 15, unique = true)
  private String vnpTransactionNo;

  @Column(length = 2)
  private String responseCode;

  @Column(length = 2)
  private String transactionStatus;
}
