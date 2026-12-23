package com.quanlyphongtro;

import static org.assertj.core.api.Assertions.*;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.entity.BillingStatement;
import com.quanlyphongtro.entity.PaymentReminder;
import com.quanlyphongtro.enums.PaymentReminderEmailStatus;
import com.quanlyphongtro.enums.PaymentReminderMilestone;
import com.quanlyphongtro.repository.PaymentReminderRepository;
import com.quanlyphongtro.service.RentalService;
import java.time.YearMonth;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Opt-in native PostgreSQL checks; run only with -Dintegration.profile=postgres-test. */
class PostgresConstraintsIT extends ApplicationFlowTest {
  @Autowired JdbcTemplate jdbc;
  @Autowired PaymentReminderRepository paymentReminders;

  @BeforeAll
  static void requirePostgres() {
    if (!System.getProperty("integration.profile", "").equals("postgres-test"))
      throw new IllegalStateException(
          "Chạy với -Dintegration.profile=postgres-test và database _test riêng.");
  }

  @Test
  void postgresPartialIndexesExist() {
    var names =
        jdbc.queryForList(
            "select indexname from pg_indexes where schemaname=current_schema() and indexdef like"
                + " '%WHERE%'",
            String.class);
    assertThat(names).contains("ux_pending_request", "ux_active_tenancy", "ux_room_cover",
        "ux_deposit_reserved", "ux_deposit_receipt");
  }

  @Test
  void postgresRejectsUnfundedOrNegativeSettlement() {
    jdbc.update("update listings set deposit=250000 where room_id=?", roomId);
    Long request = send(tenant);
    assertThatThrownBy(() -> jdbc.update("update rental_deposits set refunded=1 where request_id=?", request))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> jdbc.update("update rental_deposits set deducted=-1 where request_id=?", request))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void postgresVnpayMigrationAddsPaymentMethodAndUniqueReferences() {
    var indexes =
        jdbc.queryForList(
            "select indexname from pg_indexes where schemaname=current_schema()"
                + " and tablename='vnpay_payment_attempts'",
            String.class);
    var paymentColumns =
        jdbc.queryForList(
            "select column_name from information_schema.columns"
                + " where table_schema=current_schema() and table_name='billing_statements'",
            String.class);
    assertThat(indexes)
        .contains("ux_vnpay_payment_reference", "ux_vnpay_transaction_no", "ix_vnpay_payment_statement_created");
    assertThat(paymentColumns).contains("payment_method");
  }

  @Test
  void postgresDirectMessagingMigrationAddsIndexesAndEnforcesUniquePairAndNonblankBody() {
    var indexes =
        jdbc.queryForList(
            "select indexname from pg_indexes where schemaname=current_schema()"
                + " and tablename in ('direct_conversations','direct_messages')",
            String.class);
    assertThat(indexes)
        .contains(
            "ux_direct_conversation_room_tenant",
            "ix_direct_conversation_tenant_activity",
            "ix_direct_conversation_landlord_activity",
            "ix_direct_message_conversation_id",
            "ix_direct_message_conversation_sender_id");

    Long conversationId = directMessaging.startForTenant(roomId, tenant.getId());
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into direct_conversations(created_at,updated_at,room_id,tenant_id,landlord_id)"
                        + " values(now(),now(),?,?,?)",
                    roomId,
                    tenant.getId(),
                    owner.getId()))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into direct_messages(created_at,updated_at,conversation_id,sender_id,body)"
                        + " values(now(),now(),?,?,?)",
                    conversationId,
                    tenant.getId(),
                    "   "))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void postgresRejectsDuplicatePendingRequest() {
    Long id = send(tenant);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into"
                        + " rental_requests(created_at,updated_at,listing_id,tenant_id,status,requested_move_in,listing_version_snapshot,rent_snapshot,deposit_snapshot,title_snapshot)"
                        + " select"
                        + " created_at,updated_at,listing_id,tenant_id,status,requested_move_in,listing_version_snapshot,rent_snapshot,deposit_snapshot,title_snapshot"
                        + " from rental_requests where id=?",
                    id))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void postgresRejectsInvalidAreaAndDuplicateCover() {
    assertThatThrownBy(() -> jdbc.update("update rooms set area=-1 where id=?", roomId))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into"
                        + " room_images(created_at,updated_at,room_id,storage_key,sort_order,is_cover)"
                        + " values(now(),now(),?,'constraint-test-'||gen_random_uuid()||'.png',1,true)",
                    roomId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void postgresEnforcesOneReminderPerStatementAndMilestone() {
    var request = new Forms.Request();
    request.setRequestedMoveIn(RentalService.today());
    request.setMessage("Kiểm tra ràng buộc nhắc thanh toán");
    rentals.send(roomId, tenant.getId(), request);
    Long requestId = rentals.requests(tenant.getId(), false).getFirst().id();
    rentals.decide(requestId, owner.getId(), true, "");
    Long tenancyId = tenancies.findByRequestId(requestId).orElseThrow().getId();
    rentals.tenancy(tenancyId, owner.getId(), "receive", RentalService.today(), "", false);
    var form = new Forms.BillingDraft();
    form.setPeriod(YearMonth.from(RentalService.today()).toString());
    form.setElectricityStart(java.math.BigDecimal.ZERO);
    form.setElectricityEnd(java.math.BigDecimal.ZERO);
    form.setWaterStart(java.math.BigDecimal.ZERO);
    form.setWaterEnd(java.math.BigDecimal.ZERO);
    form.setWaterPersonCount(1);
    Long statementId = billing.createDraft(
        tenancyId, owner.getId(), form);
    billing.issue(statementId, owner.getId());
    var statement = billingStatements.findById(statementId).orElseThrow();
    var first = reminder(statement);
    paymentReminders.saveAndFlush(first);

    assertThatThrownBy(() -> paymentReminders.saveAndFlush(reminder(statement)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private PaymentReminder reminder(BillingStatement statement) {
    var reminder = new PaymentReminder();
    reminder.setBillingStatement(statement);
    reminder.setTenant(tenant);
    reminder.setMilestone(PaymentReminderMilestone.BEFORE_DUE);
    reminder.setEmailStatus(PaymentReminderEmailStatus.NOT_CONFIGURED);
    return reminder;
  }
}
