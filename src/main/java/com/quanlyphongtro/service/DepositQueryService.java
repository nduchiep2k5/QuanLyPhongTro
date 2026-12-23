package com.quanlyphongtro.service;

import static com.quanlyphongtro.service.DepositService.time;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.repository.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepositQueryService {
  private final RentalDepositRepository deposits;
  private final DepositEventRepository events;
  private final RentalRenewalRepository renewals;
  private final DepositRefundRepository refunds;
  private final PayoutAccountRepository banks;
  private final AccessService access;
  private final Clock clock;

  public record Entry(Long id, Long depositId, String title, String date, String detail,
      BigDecimal amount, String reference, String transaction, String actor) {}

  public record RefundLink(Long id, BigDecimal amount, String reference, String state) {}

  public record RefundAccount(String bank, String number, String holder) {}

  public record Row(Long id, long version, Long requestId, Long tenancyId, String title, String tenant,
      LocalDate moveIn, String message, String status, DepositTerms terms, BigDecimal amount, BigDecimal balance, BigDecimal refunded,
      BigDecimal deducted, BigDecimal excess, String due, String hold, String refundDue, String paid,
      String method, boolean pending, boolean awaitingSignature, List<Entry> history,
      List<RefundLink> refundLinks, boolean canCreateRefund, RefundAccount refundAccount,
      BigDecimal topUp, BigDecimal refundAvailable, BigDecimal additionalDepositDue) {}

  public record Overview(List<Row> rows, List<Row> pending, BigDecimal received, BigDecimal held,
      BigDecimal refunded, BigDecimal deducted, BigDecimal excess) {}

  public Overview overview(Long id, boolean owner) {
    access.role(id, owner ? Role.LANDLORD : Role.TENANT);
    var list = owner ? deposits.findByRoomLandlordIdOrderByIdDesc(id)
        : deposits.findByRequestTenantIdOrderByIdDesc(id);
    var rows = list.stream().map(this::row).toList();
    var pending = rows.stream().filter(r -> r.status().startsWith("PENDING")
        || r.status().equals("SETTLING") || r.status().equals("PARTIALLY_REFUNDED")
        || r.excess().signum() > 0 || r.additionalDepositDue().signum() > 0
        || r.refundAvailable().signum() > 0 || r.awaitingSignature()).toList();
    var held = rows.stream().map(Row::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
    var refunded = rows.stream().map(Row::refunded).reduce(BigDecimal.ZERO, BigDecimal::add);
    var deducted = rows.stream().map(Row::deducted).reduce(BigDecimal.ZERO, BigDecimal::add);
    var excess = rows.stream().map(Row::excess).reduce(BigDecimal.ZERO, BigDecimal::add);
    return new Overview(rows, pending, held.add(refunded).add(deducted), held, refunded, deducted, excess);
  }

  public List<Entry> alerts(Long tenant) {
    access.role(tenant, Role.TENANT);
    return events.findByDepositRequestTenantIdAndKindNotOrderByIdDesc(tenant, "CHECKOUT")
        .stream().map(this::entry).toList();
  }

  private Row row(RentalDeposit d) {
    var q = d.getRequest();
    var t = d.getTenancy();
    var history = events.findByDepositIdOrderByIdDesc(d.getId()).stream().map(this::entry).toList();
    var links = refunds.findByDepositIdOrderByIdDesc(d.getId()).stream()
        .map(r -> new RefundLink(r.getId(), r.getAmount(), r.getReference(), r.getState().name())).toList();
    boolean settling = d.getStatus() == DepositStatus.SETTLING || d.getStatus() == DepositStatus.PARTIALLY_REFUNDED;
    boolean active = links.stream().anyMatch(r -> List.of("OPEN", "REPORTED", "DISPUTED").contains(r.state()));
    var adjustment = DepositService.agreedDeposit(d, renewals).map(d.balance()::subtract).orElse(BigDecimal.ZERO);
    var available = settling ? d.balance() : adjustment.max(BigDecimal.ZERO);
    var refundAccount = available.signum() > 0 ? banks.findByOwnerIdAndPreferredTrue(q.getTenant().getId())
        .filter(b -> "VERIFIED".equals(b.getState()))
        .map(b -> new RefundAccount(b.getBank(), b.getAccountNumber(), b.getHolder())).orElse(null) : null;
    return new Row(d.getId(), d.getVersion(), q.getId(), t == null ? null : t.getId(),
        q.getTitleSnapshot(), q.getTenant().getFullName(), q.getRequestedMoveIn(), q.getMessage(),
        d.getStatus().name(), d.getTerms(),
        d.getAmount(), d.balance(), d.getRefunded(), d.getDeducted(), d.outstandingExcess(),
        time(d.getDueAt()), time(d.getHoldUntil()), d.getClosedAt() == null ? null :
            time(d.getClosedAt().plus(Duration.ofDays(d.getTerms().getRefundDays()))),
        time(d.getPaidAt()), d.getMethod() == null ? null : d.getMethod().name(),
        events.pending(d.getId(), clock.instant()), d.getStatus() == DepositStatus.PAID
            && t.getStatus() == TenancyStatus.PENDING_MOVE_IN, history, links,
        !active && refundAccount != null && available.compareTo(BigDecimal.ONE) >= 0, refundAccount,
        d.getTopUp(), available, adjustment.negate().max(BigDecimal.ZERO));
  }

  private Entry entry(DepositEvent e) {
    var d = e.getDeposit();
    return new Entry(e.getId(), d.getId(), d.getRequest().getTitleSnapshot(), time(e.getCreatedAt()),
        e.getDetail() + (e.getExpiresAt() == null ? "" : " đến " + time(e.getExpiresAt())),
        e.getAmount(), e.getReference() == null ? e.getResultFor() : e.getReference(),
        e.getTransactionNo(), e.getActor() == null ? "Hệ thống" : e.getActor().getFullName());
  }
}
