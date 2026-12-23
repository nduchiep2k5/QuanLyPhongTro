package com.quanlyphongtro.service;

import static com.quanlyphongtro.enums.DepositStatus.*;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@RequiredArgsConstructor
public class DepositService {
  private final RentalDepositRepository deposits;
  private final DepositEventRepository events;
  private final RoomRepository rooms;
  private final AccessService access;
  private final ApplicationEventPublisher publisher;
  private final Clock clock;

  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
      .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

  public record Notice(String owner, String tenant, String message) {}

  public static String time(Instant at) {
    return at == null ? "—" : TIME.format(at);
  }

  // RentalService already holds the room lock for all request/tenancy transitions.
  void requested(RentalRequest request) {
    if (request.getDepositSnapshot().signum() == 0) return;
    var d = new RentalDeposit();
    d.setRoom(request.getListing().getRoom());
    d.setRequest(request);
    d.setTerms(request.getListing().getTerms());
    d.setAmount(request.getDepositSnapshot());
    d.setStatus(PENDING_APPROVAL);
    deposits.save(d);
    record(d, request.getTenant(), "REQUEST", "Gửi yêu cầu thuê và đặt cọc", d.getAmount());
  }

  void decided(RentalRequest q, Account actor, Tenancy tenancy) {
    deposits.findByRequestId(q.getId()).ifPresent(d -> {
      if (d.getStatus() != PENDING_APPROVAL) throw changed();
      String detail = q.getDecisionReason();
      if (tenancy != null) {
        d.setTenancy(tenancy);
        d.setStatus(PENDING_PAYMENT);
        d.setDueAt(clock.instant().plus(Duration.ofHours(d.getTerms().getPaymentHours())));
        detail += ". Thanh toán trước " + time(d.getDueAt());
      } else {
        d.setStatus(q.getStatus() == RequestStatus.REJECTED ? REJECTED : CANCELLED);
        detail = (d.getStatus() == REJECTED ? "Từ chối: " : "Hủy: ") + detail;
      }
      record(d, actor, d.getStatus().name(), detail, BigDecimal.ZERO);
    });
  }

  private RentalDeposit locked(Long id) {
    Long roomId = deposits.roomIdFor(id).orElseThrow(AccessService::missing);
    rooms.lock(roomId).orElseThrow(AccessService::missing);
    return deposits.findById(id).orElseThrow(AccessService::missing);
  }

  private BusinessException changed() {
    return new BusinessException("Trạng thái cọc đã thay đổi hoặc đã quá hạn. Hãy tải lại trang.");
  }

  public void cancel(Long id, Long tenant) {
    var d = locked(id);
    Account actor = tenant(d, tenant);
    if (d.getStatus() != PENDING_PAYMENT || !clock.instant().isBefore(d.getDueAt())) throw changed();
    release(d, actor, CANCELLED, "Người thuê hủy trước khi thanh toán");
  }

  private Account tenant(RentalDeposit d, Long id) {
    if (!d.getRequest().getTenant().getId().equals(id)) throw AccessService.forbidden();
    return access.role(id, Role.TENANT);
  }

  private void release(RentalDeposit d, Account actor, DepositStatus status, String reason) {
    if (d.getTenancy().getStatus() != TenancyStatus.PENDING_MOVE_IN
        || d.getRoom().getStatus() != RoomStatus.RESERVED) throw changed();
    d.getTenancy().setStatus(TenancyStatus.CANCELLED);
    d.getTenancy().setClosureReason(reason);
    d.getRoom().setStatus(RoomStatus.AVAILABLE);
    d.getRequest().setStatus(RequestStatus.CANCELLED);
    d.getRequest().setProcessedBy(actor);
    d.getRequest().setProcessedAt(clock.instant());
    d.getRequest().setDecisionReason(reason);
    close(d, actor, status, actor != null && actor.getRole() == Role.LANDLORD
        ? "Chủ trọ hủy giữ phòng: " + reason : reason);
  }

  void closeTenancy(Tenancy t, String action, String reason) {
    deposits.findByTenancyId(t.getId()).ifPresent(d -> {
      if ("cancel".equals(action)) {
        release(d, t.getRoom().getLandlord(), CANCELLED, reason);
      } else {
        close(d, t.getRoom().getLandlord(), SETTLING, "Kết thúc thuê: " + reason);
      }
    });
  }

  private void close(RentalDeposit d, Account actor, DepositStatus status, String detail) {
    // A landlord may record a move-out after its actual date.
    var end = d.getTenancy().getEndDate();
    d.setClosedAt(end != null && end.isBefore(LocalDate.now(clock))
        ? end.atTime(LocalTime.MAX).atZone(clock.getZone()).toInstant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        : clock.instant());
    d.setStatus(d.getPaidAt() == null ? status : SETTLING);
    if (d.getPaidAt() != null) detail += ". Cần quyết toán số dư tiền cọc.";
    record(d, actor, d.getStatus().name(), detail, BigDecimal.ZERO);
  }

  public void checkDeadline(Long id) {
    var d = locked(id);
    Instant now = clock.instant();
    if (d.getStatus() == PENDING_PAYMENT) {
      if (!now.isBefore(d.getDueAt())) {
        release(d, null, EXPIRED, "Đã hết hạn thanh toán tiền cọc");
      } else if (!d.isReminded() && !d.getDueAt().isAfter(now.plusSeconds(1800))) {
        d.setReminded(true);
        record(d, null, "REMINDER", "Sắp đến hạn thanh toán " + time(d.getDueAt()), d.getAmount());
      }
    } else if (d.getStatus() == PAID && d.getTenancy().getStatus() == TenancyStatus.PENDING_MOVE_IN
        && !now.isBefore(d.getHoldUntil())) {
      release(d, null, SETTLING, "Hết hạn giữ phòng trước khi ký đủ hợp đồng");
    }
  }

  private void payable(RentalDeposit d) {
    if (d.getStatus() != PENDING_PAYMENT || !clock.instant().isBefore(d.getDueAt())) throw changed();
    if (events.pending(d.getId(), clock.instant()))
      throw new BusinessException("Đang chờ xác nhận VNPAY. Vui lòng không thu hoặc trả tiền lần nữa.");
  }

  public void cash(Long id, Long owner) {
    var d = locked(id);
    access.owner(d.getRoom(), owner);
    payable(d);
    saveAndNotify(paid(d, PaymentMethod.CASH, clock.instant()));
  }

  RentalDeposit forQr(Long id, Long tenantId) {
    var d = locked(id);
    tenant(d, tenantId);
    payable(d);
    return d;
  }

  boolean confirmQr(BankTransfer transfer, boolean manual) {
    var d = locked(transfer.getDepositId());
    if (d.getStatus() != PENDING_PAYMENT || !clock.instant().isBefore(d.getDueAt())
        || d.getAmount().compareTo(transfer.getAmount()) != 0
        || !d.getRoom().getLandlord().getId().equals(transfer.getOwnerId())
        || !d.getRequest().getTenant().getId().equals(transfer.getTenantId())) return false;
    var event = paid(d, PaymentMethod.VIETQR, clock.instant());
    event.setDetail(event.getDetail() + " · " + transfer.getReference());
    if (manual) event.setActor(d.getRoom().getLandlord());
    saveAndNotify(event);
    return true;
  }

  DepositEvent checkout(Long id, Long tenantId) {
    var d = locked(id);
    var actor = tenant(d, tenantId);
    payable(d);
    var attempt = event(d, actor, "CHECKOUT", "Mở thanh toán VNPAY", d.getAmount());
    attempt.setReference("DC" + UUID.randomUUID().toString().replace("-", "").substring(0, 30));
    Instant expiry = clock.instant().plusSeconds(900);
    attempt.setExpiresAt(expiry.isBefore(d.getDueAt()) ? expiry : d.getDueAt());
    return events.save(attempt);
  }

  private DepositEvent paid(RentalDeposit d, PaymentMethod method, Instant at) {
    d.setPaidAt(at);
    d.setMethod(method);
    d.setStatus(PAID);
    d.setHoldUntil(clock.instant().plus(Duration.ofDays(d.getTerms().getHoldDays())));
    boolean cash = method == PaymentMethod.CASH;
    return event(d, cash ? d.getRoom().getLandlord() : null, method.name(),
        "Đã nhận cọc " + (cash ? "trực tiếp" : "qua " + method.name()) + ". Ký trước " + time(d.getHoldUntil()),
        d.getAmount());
  }

  // Called only after merchant and signature verification in VnPayPaymentService.
  VnPayPaymentService.IpnResponse ipn(String ref, Map<String, String> data, Instant at) {
    Long id = events.depositIdFor(ref).orElse(null);
    if (id == null) return new VnPayPaymentService.IpnResponse("01", "Order not found");
    var d = locked(id);
    var attempt = events.findByReference(ref).orElseThrow();
    if (events.existsByResultFor(ref))
      return new VnPayPaymentService.IpnResponse("02", "Order already confirmed");
    if (!d.getAmount().movePointRight(2).toBigIntegerExact().toString().equals(data.get("vnp_Amount"))
        || d.getAmount().compareTo(attempt.getAmount()) != 0
        || !"VND".equals(data.getOrDefault("vnp_CurrCode", "VND")))
      return new VnPayPaymentService.IpnResponse("04", "Invalid amount");
    String code = data.getOrDefault("vnp_ResponseCode", "");
    String status = data.getOrDefault("vnp_TransactionStatus", "");
    String transaction = data.getOrDefault("vnp_TransactionNo", "");
    boolean success = "00".equals(code) && "00".equals(status);
    if (!code.matches("[0-9]{2}") || !status.matches("[0-9]{2}")
        || !transaction.matches("[0-9]{1,64}") || (success && transaction.matches("0+")))
      return new VnPayPaymentService.IpnResponse("99", "Invalid transaction result");

    if (success && events.existsByTransactionNoAndKindIn(transaction, List.of("VNPAY", "EXCESS")))
      return new VnPayPaymentService.IpnResponse("02", "Transaction already recorded");
    if (d.getStatus() == PENDING_PAYMENT && !clock.instant().isBefore(d.getDueAt()))
      release(d, null, EXPIRED, "Đã hết hạn thanh toán tiền cọc");
    DepositEvent result;
    if (!success) {
      result = event(d, null, "FAILED", "Thanh toán VNPAY thất bại, mã " + code, d.getAmount());
    } else if (d.getStatus() == PENDING_PAYMENT && at.isBefore(d.getDueAt())
        && at.isBefore(attempt.getExpiresAt()) && !at.isBefore(attempt.getCreatedAt().minusSeconds(1))) {
      result = paid(d, PaymentMethod.VNPAY, at);
    } else {
      d.setExcess(d.getExcess().add(d.getAmount()));
      result = event(d, null, "EXCESS", "VNPAY đến muộn hoặc thừa, cần hoàn riêng", d.getAmount());
    }
    result.setResultFor(ref);
    result.setTransactionNo(transaction);
    result.setResponseCode(code);
    result.setTransactionStatus(status);
    saveAndNotify(result);
    return new VnPayPaymentService.IpnResponse("00", "Confirm Success");
  }

  public void settle(Long id, Long owner, long version, String action, BigDecimal amount, String reason) {
    var d = locked(id);
    access.owner(d.getRoom(), owner);
    if (d.getVersion() != version) throw changed();
    RentalService.checkReason(reason);
    boolean extra = "EXCESS_RETURN".equals(action);
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2
        || amount.compareTo(extra ? d.outstandingExcess() : d.balance()) > 0)
      throw new BusinessException("Số tiền phải dương và không vượt số dư tương ứng.");
    String detail;
    if (extra) {
      d.setExcessReturned(d.getExcessReturned().add(amount));
      detail = "Xác nhận đã hoàn khoản thừa";
    } else {
      if (d.getStatus() != SETTLING && d.getStatus() != PARTIALLY_REFUNDED) throw changed();
      if ("REFUND".equals(action)) {
        d.setRefunded(d.getRefunded().add(amount));
        detail = "Xác nhận đã hoàn thủ công";
      } else if ("DEDUCT".equals(action)) {
        d.setDeducted(d.getDeducted().add(amount));
        detail = "Khấu trừ";
      } else throw changed();
      if (d.balance().signum() == 0)
        d.setStatus(d.getRefunded().signum() == 0 ? DEDUCTED : REFUNDED);
      else if (d.getRefunded().signum() > 0) d.setStatus(PARTIALLY_REFUNDED);
    }
    record(d, d.getRoom().getLandlord(), action, detail + ": " + reason, amount);
  }

  private void record(RentalDeposit d, Account actor, String kind, String detail, BigDecimal amount) {
    saveAndNotify(event(d, actor, kind, detail, amount));
  }

  private DepositEvent event(RentalDeposit d, Account actor, String kind, String detail, BigDecimal amount) {
    var event = new DepositEvent();
    event.setDeposit(d);
    event.setActor(actor);
    event.setKind(kind);
    event.setDetail(detail);
    event.setAmount(amount);
    return event;
  }

  private void saveAndNotify(DepositEvent event) {
    events.save(event);
    var d = event.getDeposit();
    var amount = event.getAmount();
    publisher.publishEvent(new Notice(d.getRoom().getLandlord().getEmail(),
          d.getRequest().getTenant().getEmail(), "Cọc #" + d.getId() + " · " + d.getRoom().getCode()
          + " — " + event.getDetail() + (amount.signum() > 0 ? " · " + amount + " ₫" : "")));
  }
}
