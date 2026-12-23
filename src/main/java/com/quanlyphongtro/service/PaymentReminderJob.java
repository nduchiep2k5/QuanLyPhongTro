package com.quanlyphongtro.service;

import com.quanlyphongtro.enums.BillingStatementStatus;
import com.quanlyphongtro.repository.BillingStatementRepository;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PaymentReminderJob {
  private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private final BillingStatementRepository statements;
  private final PaymentReminderDeliveryService delivery;
  private final Clock clock;

  @Value("${app.payment-reminders.before-days:3}")
  private int beforeDueDays;

  @PostConstruct
  void validateConfiguration() {
    validateBeforeDueDays();
  }

  @Scheduled(cron = "${app.payment-reminders.cron:0 0 9 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void runDaily() {
    runForDate(LocalDate.now(clock.withZone(ZONE)));
  }

  public void runForDate(LocalDate today) {
    validateBeforeDueDays();
    statements.findByStatusAndPaidAtIsNullAndDueDateLessThanEqual(
            BillingStatementStatus.ISSUED, today.plusDays(beforeDueDays))
        .stream()
        .map(statement -> statement.getId())
        .forEach(id -> delivery.deliverForDate(id, today, beforeDueDays));
  }

  private void validateBeforeDueDays() {
    if (beforeDueDays < 1 || beforeDueDays > 365)
      throw new IllegalStateException("app.payment-reminders.before-days phải nằm trong khoảng 1–365.");
  }
}
