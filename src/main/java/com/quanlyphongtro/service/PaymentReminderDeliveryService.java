package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.BillingStatement;
import com.quanlyphongtro.entity.PaymentReminder;
import com.quanlyphongtro.enums.BillingStatementStatus;
import com.quanlyphongtro.enums.PaymentReminderEmailStatus;
import com.quanlyphongtro.enums.PaymentReminderMilestone;
import com.quanlyphongtro.repository.BillingStatementRepository;
import com.quanlyphongtro.repository.PaymentReminderRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentReminderDeliveryService {
  private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final EnumSet<PaymentReminderEmailStatus> RETRYABLE =
      EnumSet.of(PaymentReminderEmailStatus.FAILED, PaymentReminderEmailStatus.NOT_CONFIGURED);

  private final BillingStatementRepository statements;
  private final PaymentReminderRepository reminders;
  private final JavaMailSender mailSender;
  private final Clock clock;

  @Value("${app.mail-mode:smtp}")
  private String mailMode;

  @Value("${app.mail-from:no-reply@example.invalid}")
  private String mailFrom;

  @Value("${app.base-url:http://localhost:8080}")
  private String baseUrl;

  @Transactional
  public void deliverForDate(Long statementId, LocalDate today, int beforeDueDays) {
    BillingStatement statement = statements.lockById(statementId).orElse(null);
    if (statement == null
        || statement.getStatus() != BillingStatementStatus.ISSUED
        || statement.getPaidAt() != null
        || statement.getDueDate() == null) return;

    for (PaymentReminder previous : reminders
        .findByBillingStatementIdAndEmailStatusInOrderByCreatedAtAsc(statementId, RETRYABLE)) {
      attemptEmail(previous, today);
    }

    PaymentReminderMilestone milestone = milestoneFor(statement.getDueDate(), today, beforeDueDays);
    if (milestone == null) return;

    PaymentReminder reminder = reminders
        .findByBillingStatementIdAndMilestone(statementId, milestone)
        .orElseGet(() -> createReminder(statement, milestone));
    attemptEmail(reminder, today);
  }

  static PaymentReminderMilestone milestoneFor(LocalDate dueDate, LocalDate today, int beforeDueDays) {
    if (dueDate.isBefore(today)) return PaymentReminderMilestone.OVERDUE;
    if (dueDate.isEqual(today)) return PaymentReminderMilestone.DUE_TODAY;
    long daysUntilDue = java.time.temporal.ChronoUnit.DAYS.between(today, dueDate);
    return daysUntilDue <= beforeDueDays ? PaymentReminderMilestone.BEFORE_DUE : null;
  }

  private PaymentReminder createReminder(
      BillingStatement statement, PaymentReminderMilestone milestone) {
    var reminder = new PaymentReminder();
    reminder.setBillingStatement(statement);
    reminder.setTenant(statement.getTenancy().getTenant());
    reminder.setMilestone(milestone);
    reminder.setEmailStatus(PaymentReminderEmailStatus.NOT_CONFIGURED);
    return reminders.saveAndFlush(reminder);
  }

  private void attemptEmail(PaymentReminder reminder, LocalDate today) {
    if (!"smtp".equalsIgnoreCase(mailMode)
        || reminder.getEmailStatus() == PaymentReminderEmailStatus.SENT) return;
    if (reminder.getEmailAttemptedAt() != null
        && LocalDate.ofInstant(reminder.getEmailAttemptedAt(), ZONE).equals(today)) return;

    reminder.setEmailAttemptedAt(clock.instant());
    reminder.setEmailAttempts(reminder.getEmailAttempts() + 1);
    reminder.setEmailLastError(null);
    try {
      mailSender.send(email(reminder));
      reminder.setEmailStatus(PaymentReminderEmailStatus.SENT);
      reminder.setEmailSentAt(clock.instant());
    } catch (RuntimeException failure) {
      reminder.setEmailStatus(PaymentReminderEmailStatus.FAILED);
      String detail = failure.getMessage();
      String error = failure.getClass().getSimpleName()
          + (detail == null || detail.isBlank() ? "" : ": " + detail.trim());
      reminder.setEmailLastError(error.substring(0, Math.min(error.length(), 1000)));
    }
    reminders.save(reminder);
  }

  private SimpleMailMessage email(PaymentReminder reminder) {
    BillingStatement statement = reminder.getBillingStatement();
    String period = java.time.YearMonth.from(statement.getPeriodStart()).toString();
    var message = new SimpleMailMessage();
    message.setFrom(mailFrom);
    message.setTo(reminder.getTenant().getEmail());
    message.setSubject("Nhắc thanh toán bảng kê " + period + " — Trọ Việt");
    message.setText(
        "Xin chào " + reminder.getTenant().getFullName() + ",\n\n"
            + reminderMessage(reminder.getMilestone(), statement)
            + "\nSố tiền: " + statement.getTotalAmount() + " ₫"
            + "\nXem bảng kê: " + baseUrl + "/tenant/billing/" + statement.getId()
            + "\n\nTrọ Việt");
    return message;
  }

  static String reminderMessage(PaymentReminderMilestone milestone, BillingStatement statement) {
    String period = java.time.YearMonth.from(statement.getPeriodStart()).toString();
    return switch (milestone) {
      case BEFORE_DUE -> "Bảng kê kỳ " + period + " sắp đến hạn thanh toán ngày "
          + statement.getDueDate() + ".";
      case DUE_TODAY -> "Bảng kê kỳ " + period + " đến hạn thanh toán hôm nay ("
          + statement.getDueDate() + ").";
      case OVERDUE -> "Bảng kê kỳ " + period + " đã quá hạn thanh toán từ ngày "
          + statement.getDueDate() + ".";
    };
  }
}
