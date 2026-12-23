package com.quanlyphongtro.service;

import com.quanlyphongtro.enums.TenancyStatus;
import com.quanlyphongtro.repository.TenancyRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
@Slf4j
public class ContractReminderJob {
  private final TenancyRepository tenancies;
  private final RentalContractService contracts;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final JavaMailSender mail;
  @Value("${app.mail-mode:smtp}") private String mode;
  @Value("${app.base-url}") private String baseUrl;
  @Value("${app.mail-from}") private String from;

  @Scheduled(cron = "${app.contract-reminders.cron:0 0 9 * * *}", zone = "Asia/Ho_Chi_Minh")
  public void run() {
    if (!"smtp".equalsIgnoreCase(mode)) return;
    LocalDate today = LocalDate.now(clock);
    for (var tenancy : tenancies.findByStatusAndContractEndDateBetween(
        TenancyStatus.ACTIVE, today, today.plusDays(30))) {
      try {
        transactions.executeWithoutResult(status -> remind(tenancy.getId(), today));
      } catch (RuntimeException ex) {
        log.warn("Không thể tạo nhắc hạn hợp đồng cho hồ sơ {}", tenancy.getId(), ex);
      }
    }
  }

  private void remind(Long id, LocalDate today) {
    var tenancy = tenancies.lockById(id).orElse(null);
    if (tenancy == null || tenancy.getStatus() != TenancyStatus.ACTIVE || tenancy.getContractEndDate() == null)
      return;
    long remaining = ChronoUnit.DAYS.between(today, tenancy.getContractEndDate());
    if (remaining < 0 || remaining > 30) return;
    int milestone = remaining <= 7 ? 7 : remaining <= 15 ? 15 : 30;
    if (tenancy.getContractReminderDays() != null && tenancy.getContractReminderDays() <= milestone) return;
    tenancy.setContractReminderDays(milestone);
    contracts.notifyParties(tenancy, "Hợp đồng sắp hết hạn vào " + tenancy.getContractEndDate() + ".");
  }

  @Async("applicationTaskExecutor")
  @TransactionalEventListener
  public void send(RentalContractService.Notice notice) {
    if (!"smtp".equalsIgnoreCase(mode)) return;
    var message = new SimpleMailMessage();
    message.setFrom(from);
    message.setTo(notice.email());
    message.setSubject("Hợp đồng thuê phòng — Trọ Việt");
    message.setText(notice.message() + "\n" + baseUrl + notice.path());
    try {
      mail.send(message);
    } catch (RuntimeException ex) {
      log.warn("Không gửi được email hợp đồng ({})", ex.getClass().getSimpleName());
    }
  }
}
