package com.quanlyphongtro.service;

import com.quanlyphongtro.repository.*;
import java.time.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Slf4j
@RequiredArgsConstructor
public class PlanReminderJob {
  private final AccountRepository accounts;
  private final OwnerPlanRepository plans;
  private final Clock clock;
  private final TransactionTemplate tx;
  private final JavaMailSender mail;
  private final ApplicationEventPublisher publisher;

  @Value("${app.mail-mode:smtp}") private String mode;
  @Value("${app.base-url}") private String baseUrl;
  @Value("${app.mail-from}") private String from;

  record Reminder(String email, String deadline) {}

  @Scheduled(cron = "${app.plans.cron:0 0 * * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    var now = clock.instant();
    for (var plan : plans.findByExpiresAtBetween(now, now.plus(Duration.ofDays(7)))) {
      try {
        tx.executeWithoutResult(status -> remind(plan.getOwnerId()));
      } catch (RuntimeException ex) {
        log.error("Không thể nhắc hạn gói #{}", plan.getId(), ex);
      }
    }
  }

  private void remind(Long id) {
    var owner = accounts.lock(id).orElseThrow();
    var current = plans.findByOwnerId(owner.getId()).orElseThrow();
    var remaining = Duration.between(clock.instant(), current.getExpiresAt());
    if (remaining.isNegative() || remaining.compareTo(Duration.ofDays(7)) > 0) return;
    int days = remaining.compareTo(Duration.ofDays(1)) <= 0 ? 1
        : remaining.compareTo(Duration.ofDays(3)) <= 0 ? 3 : 7;
    if (current.getReminderDays() > 0 && current.getReminderDays() <= days) return;
    current.setReminderDays(days);
    publisher.publishEvent(new Reminder(owner.getEmail(), DepositService.time(current.getExpiresAt())));
  }

  @Async("applicationTaskExecutor")
  @TransactionalEventListener
  public void notify(Reminder reminder) {
    if (!"smtp".equalsIgnoreCase(mode)) return;
    var msg = new SimpleMailMessage();
    msg.setTo(reminder.email());
    msg.setFrom(from);
    msg.setSubject("Gói quản lý sắp hết hạn — Trọ Việt");
    msg.setText("Gói hết hạn lúc " + reminder.deadline() + " (giờ Việt Nam). Gia hạn tại "
        + baseUrl + "/landlord/services");
    try {
      mail.send(msg);
    } catch (RuntimeException failure) {
      log.warn("Không gửi được thư nhắc gia hạn ({})", failure.getClass().getSimpleName());
    }
  }
}
