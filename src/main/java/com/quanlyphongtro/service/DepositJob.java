package com.quanlyphongtro.service;

import com.quanlyphongtro.repository.RentalDepositRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@EnableAsync
@Slf4j
@RequiredArgsConstructor
public class DepositJob {
  private final RentalDepositRepository deposits;
  private final DepositService service;
  private final Clock clock;
  private final JavaMailSender mail;

  @Value("${app.mail-mode:smtp}") private String mode;
  @Value("${app.mail-from}") private String from;
  @Value("${app.base-url}") private String baseUrl;

  @Scheduled(cron = "${app.deposits.cron:0 * * * * *}")
  public void run() {
    var now = clock.instant();
    for (var id : deposits.due(now, now.plusSeconds(1800))) {
      try {
        service.checkDeadline(id);
      } catch (RuntimeException ex) {
        log.error("Không thể kiểm tra hạn cọc {}", id, ex);
      }
    }
  }

  @Async("applicationTaskExecutor")
  @TransactionalEventListener
  public void notifyParticipants(DepositService.Notice notice) {
    if (!"smtp".equalsIgnoreCase(mode)) return;
    send(notice.owner(), notice.message(), "/landlord/deposits");
    send(notice.tenant(), notice.message(), "/tenant/deposits");
  }

  private void send(String to, String detail, String path) {
    var message = new SimpleMailMessage();
    message.setFrom(from);
    message.setTo(to);
    message.setSubject("Thông báo tiền cọc — Trọ Việt");
    message.setText(detail + "\n\n" + baseUrl + path);
    try {
      mail.send(message);
    } catch (RuntimeException ex) {
      log.warn("Không gửi được email cọc, thông báo vẫn lưu trong tài khoản ({})",
          ex.getClass().getSimpleName());
    }
  }
}
