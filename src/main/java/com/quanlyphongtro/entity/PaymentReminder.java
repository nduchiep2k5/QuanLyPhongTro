package com.quanlyphongtro.entity;

import com.quanlyphongtro.enums.PaymentReminderEmailStatus;
import com.quanlyphongtro.enums.PaymentReminderMilestone;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(
    name = "payment_reminders",
    uniqueConstraints =
        @UniqueConstraint(
            name = "ux_payment_reminder_statement_milestone",
            columnNames = {"billing_statement_id", "milestone"}))
public class PaymentReminder extends BaseEntity {
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "billing_statement_id", nullable = false)
  private BillingStatement billingStatement;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(nullable = false)
  private Account tenant;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private PaymentReminderMilestone milestone;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private PaymentReminderEmailStatus emailStatus;

  @Column(nullable = false)
  private int emailAttempts;

  private Instant emailAttemptedAt;

  private Instant emailSentAt;

  @Column(length = 1000)
  private String emailLastError;
}
