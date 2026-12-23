package com.quanlyphongtro.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.quanlyphongtro.entity.Account;
import com.quanlyphongtro.entity.BillingStatement;
import com.quanlyphongtro.entity.PaymentReminder;
import com.quanlyphongtro.entity.Tenancy;
import com.quanlyphongtro.enums.BillingStatementStatus;
import com.quanlyphongtro.enums.PaymentReminderEmailStatus;
import com.quanlyphongtro.enums.PaymentReminderMilestone;
import com.quanlyphongtro.repository.BillingStatementRepository;
import com.quanlyphongtro.repository.PaymentReminderRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

class PaymentReminderDeliveryServiceTest {
  private final BillingStatementRepository statements = mock(BillingStatementRepository.class);
  private final PaymentReminderRepository reminders = mock(PaymentReminderRepository.class);
  private final JavaMailSender mailSender = mock(JavaMailSender.class);
  private final AdjustableClock clock = new AdjustableClock();
  private final List<PaymentReminder> stored = new ArrayList<>();
  private PaymentReminderDeliveryService service;
  private BillingStatement statement;

  @BeforeEach
  void setUp() {
    stored.clear();
    service = new PaymentReminderDeliveryService(statements, reminders, mailSender, clock);
    ReflectionTestUtils.setField(service, "mailMode", "local");
    ReflectionTestUtils.setField(service, "mailFrom", "billing@example.test");
    ReflectionTestUtils.setField(service, "baseUrl", "https://tro.example.test");

    var tenant = new Account();
    tenant.setEmail("tenant@example.test");
    tenant.setFullName("Người thuê");
    var tenancy = new Tenancy();
    tenancy.setTenant(tenant);
    statement = new BillingStatement();
    statement.setId(45L);
    statement.setTenancy(tenancy);
    statement.setStatus(BillingStatementStatus.ISSUED);
    statement.setPeriodStart(LocalDate.of(2026, 11, 1));
    statement.setDueDate(LocalDate.of(2026, 12, 5));
    statement.setTotalAmount(new BigDecimal("2500000.00"));

    when(statements.lockById(45L)).thenReturn(Optional.of(statement));
    when(reminders.findByBillingStatementIdAndEmailStatusInOrderByCreatedAtAsc(any(), any()))
        .thenAnswer(invocation -> {
          @SuppressWarnings("unchecked")
          var statuses = (EnumSet<PaymentReminderEmailStatus>) invocation.getArgument(1);
          return stored.stream().filter(r -> statuses.contains(r.getEmailStatus())).toList();
        });
    when(reminders.findByBillingStatementIdAndMilestone(any(), any()))
        .thenAnswer(invocation -> stored.stream()
            .filter(r -> r.getMilestone() == invocation.getArgument(1))
            .findFirst());
    when(reminders.saveAndFlush(any())).thenAnswer(invocation -> {
      PaymentReminder reminder = invocation.getArgument(0);
      stored.add(reminder);
      return reminder;
    });
    when(reminders.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
  }

  @Test
  void classifiesTheBeforeDueDueTodayAndOverdueDates() {
    LocalDate due = LocalDate.of(2026, 12, 5);
    assertThat(PaymentReminderDeliveryService.milestoneFor(due, due.minusDays(3), 3))
        .isEqualTo(PaymentReminderMilestone.BEFORE_DUE);
    assertThat(PaymentReminderDeliveryService.milestoneFor(due, due.minusDays(5), 5))
        .isEqualTo(PaymentReminderMilestone.BEFORE_DUE);
    assertThat(PaymentReminderDeliveryService.milestoneFor(due, due, 3))
        .isEqualTo(PaymentReminderMilestone.DUE_TODAY);
    assertThat(PaymentReminderDeliveryService.milestoneFor(due, due.plusDays(1), 3))
        .isEqualTo(PaymentReminderMilestone.OVERDUE);
    assertThat(PaymentReminderDeliveryService.milestoneFor(due, due.minusDays(4), 3)).isNull();
  }

  @Test
  void createsOnlyOneInAppReminderPerMilestoneWhenTheJobRunsMoreThanOnce() {
    LocalDate due = statement.getDueDate();
    for (LocalDate runDate : List.of(due.minusDays(3), due, due.plusDays(1))) {
      service.deliverForDate(45L, runDate, 3);
      service.deliverForDate(45L, runDate, 3);
    }

    assertThat(stored).hasSize(3);
    assertThat(stored).extracting(PaymentReminder::getMilestone)
        .containsExactlyInAnyOrder(
            PaymentReminderMilestone.BEFORE_DUE,
            PaymentReminderMilestone.DUE_TODAY,
            PaymentReminderMilestone.OVERDUE);
    assertThat(stored).allMatch(r -> r.getEmailStatus() == PaymentReminderEmailStatus.NOT_CONFIGURED);
    verifyNoInteractions(mailSender);
  }

  @Test
  void paidStatementDoesNotReceiveNewRemindersOrEmails() {
    statement.setPaidAt(Instant.parse("2026-12-04T04:00:00Z"));
    ReflectionTestUtils.setField(service, "mailMode", "smtp");

    service.deliverForDate(45L, statement.getDueDate(), 3);

    assertThat(stored).isEmpty();
    verifyNoInteractions(mailSender);
  }

  @Test
  void repeatedSuccessfulRunDoesNotSendTheSameMilestoneEmailTwice() {
    ReflectionTestUtils.setField(service, "mailMode", "smtp");
    clock.set(statement.getDueDate().atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());

    service.deliverForDate(45L, statement.getDueDate(), 3);
    service.deliverForDate(45L, statement.getDueDate(), 3);

    assertThat(stored).hasSize(1);
    assertThat(stored.getFirst().getEmailStatus()).isEqualTo(PaymentReminderEmailStatus.SENT);
    assertThat(stored.getFirst().getEmailAttempts()).isEqualTo(1);
    verify(mailSender, times(1)).send(any(SimpleMailMessage.class));
  }

  @Test
  void failedEmailIsRecordedAndRetriedOnALaterRunWithoutCreatingAnotherNotice() {
    ReflectionTestUtils.setField(service, "mailMode", "smtp");
    doThrow(new MailSendException("SMTP offline"))
        .doNothing()
        .when(mailSender)
        .send(any(SimpleMailMessage.class));
    LocalDate due = statement.getDueDate();
    clock.set(due.atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());

    service.deliverForDate(45L, due, 3);
    PaymentReminder failed = stored.getFirst();
    assertThat(failed.getEmailStatus()).isEqualTo(PaymentReminderEmailStatus.FAILED);
    assertThat(failed.getEmailAttempts()).isEqualTo(1);
    assertThat(failed.getEmailLastError()).contains("SMTP offline");
    assertThat(statement.getStatus()).isEqualTo(BillingStatementStatus.ISSUED);
    assertThat(statement.getPaidAt()).isNull();

    service.deliverForDate(45L, due, 3);
    assertThat(stored).hasSize(1);
    assertThat(failed.getEmailAttempts()).isEqualTo(1);

    clock.set(due.plusDays(1).atTime(9, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
    service.deliverForDate(45L, due.plusDays(1), 3);
    assertThat(stored).hasSize(2);
    assertThat(stored.getFirst()).isSameAs(failed);
    assertThat(failed.getEmailStatus()).isEqualTo(PaymentReminderEmailStatus.SENT);
    assertThat(failed.getEmailAttempts()).isEqualTo(2);
    assertThat(failed.getEmailLastError()).isNull();
  }

  private static class AdjustableClock extends Clock {
    private Instant instant = Instant.parse("2026-12-01T04:00:00Z");

    void set(Instant instant) {
      this.instant = instant;
    }

    @Override
    public ZoneId getZone() {
      return ZoneId.of("Asia/Ho_Chi_Minh");
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return instant;
    }
  }
}
