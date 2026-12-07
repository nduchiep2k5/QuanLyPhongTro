package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.PaymentReminder;
import com.quanlyphongtro.enums.PaymentReminderEmailStatus;
import com.quanlyphongtro.enums.PaymentReminderMilestone;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.repository.PaymentReminderRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentReminderService {
  private final PaymentReminderRepository reminders;
  private final AccessService access;

  public record NotificationView(
      Long id,
      Long statementId,
      String title,
      String address,
      String period,
      LocalDate dueDate,
      String message,
      PaymentReminderMilestone milestone,
      Instant createdAt,
      PaymentReminderEmailStatus emailStatus,
      int emailAttempts) {}

  @Transactional(readOnly = true)
  public List<NotificationView> notificationsForTenant(Long tenantId) {
    access.role(tenantId, Role.TENANT);
    return reminders.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
        .map(this::toView)
        .toList();
  }

  private NotificationView toView(PaymentReminder reminder) {
    var statement = reminder.getBillingStatement();
    return new NotificationView(
        reminder.getId(),
        statement.getId(),
        statement.getTenancy().getRequest().getTitleSnapshot(),
        statement.getTenancy().getRoomAddressSnapshot(),
        java.time.YearMonth.from(statement.getPeriodStart()).toString(),
        statement.getDueDate(),
        PaymentReminderDeliveryService.reminderMessage(reminder.getMilestone(), statement),
        reminder.getMilestone(),
        reminder.getCreatedAt(),
        reminder.getEmailStatus(),
        reminder.getEmailAttempts());
  }
}
