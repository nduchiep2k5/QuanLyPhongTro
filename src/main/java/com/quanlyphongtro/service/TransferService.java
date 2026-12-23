package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@RequiredArgsConstructor
public class TransferService {
  private final BankTransferRepository transfers;
  private final BankReceiptRepository receipts;
  private final PayoutAccountRepository banks;
  private final BillingStatementRepository bills;
  private final VnPayPaymentAttemptRepository attempts;
  private final RentalDepositRepository deposits;
  private final DepositService depositService;
  private final PlanService plans;
  private final AccessService access;
  private final Clock clock;

  public Long open(Long tenantId, String kind, Long id) {
    access.role(tenantId, Role.TENANT);
    var t = new BankTransfer();
    t.setTenantId(tenantId);
    Optional<BankTransfer> existing;
    if ("deposit".equals(kind)) {
      var d = depositService.forQr(id, tenantId);
      t.setDepositId(id);
      t.setAmount(d.getAmount());
      t.setOwnerId(d.getRoom().getLandlord().getId());
      existing = transfers.findByDepositId(id);
    } else if ("bill".equals(kind)) {
      var bill = bills.lockById(id).orElseThrow(AccessService::missing);
      if (!bill.getTenancy().getTenant().getId().equals(tenantId)) throw AccessService.forbidden();
      if (!unpaid(bill) || attempts.findTopByStatementIdAndStatusOrderByCreatedAtDesc(id,
          VnPayAttemptStatus.PENDING).filter(a -> a.getExpiresAt().isAfter(clock.instant())).isPresent())
        throw new BusinessException("Bảng kê chưa phát hành, đã thu hoặc đang chờ VNPAY.");
      t.setStatementId(id);
      t.setAmount(bill.getTotalAmount());
      t.setOwnerId(bill.getTenancy().getRoom().getLandlord().getId());
      existing = transfers.findByStatementId(id);
    } else throw AccessService.missing();
    if (existing.isPresent()) return existing.get().getId();
    access.role(t.getOwnerId(), Role.LANDLORD);
    var bank = banks.findByOwnerIdAndPreferredTrue(t.getOwnerId()).orElseThrow(() ->
        new BusinessException("Chủ trọ chưa có tài khoản đã xác minh. Vui lòng liên hệ để trả trực tiếp."));
    if (t.getAmount().signum() <= 0 || t.getAmount().stripTrailingZeros().scale() > 0)
      throw new BusinessException("VietQR yêu cầu số tiền nguyên đồng dương. Vui lòng trả trực tiếp.");
    t.setAccountId(bank.getId());
    t.setReference((t.getDepositId() == null ? "HD" : "COC")
        + ThreadLocalRandom.current().nextLong(100000000000000L, 1000000000000000L));
    return transfers.save(t).getId();
  }

  private boolean unpaid(BillingStatement bill) {
    return bill.getStatus() == BillingStatementStatus.ISSUED && bill.getPaidAt() == null;
  }

  private boolean payable(BankTransfer t) {
    if (t.getConfirmedAt() != null) return false;
    if (t.getStatementId() != null) return unpaid(bills.findById(t.getStatementId()).orElseThrow());
    var d = deposits.findById(t.getDepositId()).orElseThrow();
    return d.getStatus() == DepositStatus.PENDING_PAYMENT && clock.instant().isBefore(d.getDueAt());
  }

  public record Detail(BankTransfer transfer, PayoutAccount bank, boolean open, String due, String room, String tenant) {}

  private Detail detail(BankTransfer t) {
    RentalDeposit d = t.getDepositId() == null ? null : deposits.findById(t.getDepositId()).orElseThrow();
    var tenancy = d != null ? d.getTenancy() : bills.findById(t.getStatementId()).orElseThrow().getTenancy();
    return new Detail(t, banks.findById(t.getAccountId()).orElseThrow(), payable(t),
        d == null ? null : DepositService.time(d.getDueAt()), tenancy.getRoom().getCode(),
        tenancy.getTenant().getFullName());
  }

  public Detail view(Long tenant, Long id) {
    access.role(tenant, Role.TENANT);
    var t = transfers.findById(id).orElseThrow(AccessService::missing);
    if (!t.getTenantId().equals(tenant)) throw AccessService.forbidden();
    return detail(t);
  }

  public List<Detail> history(Long actor, boolean owner) {
    access.role(actor, owner ? Role.LANDLORD : Role.TENANT);
    return (owner ? transfers.findByOwnerIdOrderByIdDesc(actor)
        : transfers.findByTenantIdOrderByIdDesc(actor)).stream().map(this::detail).toList();
  }

  public List<BankReceipt> receipts(Long actor) {
    access.role(actor, Role.LANDLORD);
    return receipts.findByOwnerIdOrderByIdDesc(actor);
  }

  public byte[] image(Long tenant, Long id) {
    var detail = view(tenant, id);
    if (!detail.open()) throw new BusinessException("Khoản này không còn chờ thanh toán.");
    return VietQr.png(detail.bank(), detail.transfer());
  }

  public void report(Long tenant, Long id) {
    access.role(tenant, Role.TENANT);
    var t = transfers.lock(id).orElseThrow(AccessService::missing);
    if (!t.getTenantId().equals(tenant)) throw AccessService.forbidden();
    if (!payable(t)) throw new BusinessException("Giao dịch đã đóng.");
    if (t.getReportedAt() == null) t.setReportedAt(clock.instant());
  }

  public void confirm(Long owner, Long id, String bankRef) {
    access.role(owner, Role.LANDLORD);
    var t = transfers.lock(id).orElseThrow(AccessService::missing);
    if (!t.getOwnerId().equals(owner)) throw AccessService.forbidden();
    if (!bankRef.matches("[A-Za-z0-9._/-]{3,64}"))
      throw new BusinessException("Nhập mã giao dịch thực tế trên sao kê.");
    if (!apply(t, owner, bankRef.toUpperCase(Locale.ROOT)))
      throw new BusinessException("Khoản đã thanh toán hoặc hết hạn. Vui lòng đối soát trước khi hoàn.");
  }

  private boolean apply(BankTransfer t, Long actor, String reference) {
    if (t.getConfirmedAt() != null) return false;
    if (t.getDepositId() != null) {
      if (!depositService.confirmQr(t, actor != null)) return false;
    } else {
      var bill = bills.lockById(t.getStatementId()).orElseThrow();
      if (!unpaid(bill) || bill.getTotalAmount().compareTo(t.getAmount()) != 0
          || !bill.getTenancy().getRoom().getLandlord().getId().equals(t.getOwnerId())
          || !bill.getTenancy().getTenant().getId().equals(t.getTenantId())) return false;
      bill.setPaidAt(clock.instant());
      bill.setPaidAmount(t.getAmount());
      bill.setPaymentMethod(PaymentMethod.VIETQR);
      if (actor != null) bill.setReceivedBy(access.role(actor, Role.LANDLORD));
    }
    t.setConfirmedAt(clock.instant());
    t.setConfirmedBy(actor);
    t.setBankReference(reference);
    return true;
  }

  // The controller authenticates the exact request bytes with the secret of this bank connection.
  public boolean reconcile(Long bankId, String bankName, String account, String code, BigDecimal amount,
      String transaction) {
    var bank = banks.findById(bankId).orElseThrow(AccessService::missing);
    if (!"VERIFIED".equals(bank.getState()) || !bank.getAccountNumber().equals(account)
        || !bank.getBank().equalsIgnoreCase(bankName) || !transaction.matches("[0-9]{1,30}")
        || amount == null || amount.signum() <= 0 || amount.scale() > 2
        || amount.compareTo(new BigDecimal("999999999999.99")) > 0) return false;
    var id = transfers.idFor(code).orElse(null);
    if (id == null) return false;
    var t = transfers.lock(id).orElseThrow();
    if (!t.getAccountId().equals(bankId)) return false;
    String key = bankId + ":" + transaction;
    if (receipts.existsByProviderKey(key)) return true;
    var r = new BankReceipt();
    r.setOwnerId(t.getOwnerId());
    r.setTransferId(id);
    r.setAmount(amount);
    r.setProviderKey(key);
    if (amount.compareTo(t.getAmount()) != 0) r.setOutcome("AMOUNT");
    else if (!plans.autoMatch(t.getOwnerId())) r.setOutcome("MANUAL");
    else r.setOutcome(apply(t, null, "SEPAY:" + transaction) ? "MATCHED" : "REVIEW");
    receipts.save(r);
    return true;
  }

  public void resolve(Long owner, Long id, String note) {
    access.role(owner, Role.LANDLORD);
    var r = receipts.findById(id).orElseThrow(AccessService::missing);
    if (!r.getOwnerId().equals(owner)) throw AccessService.forbidden();
    if ("MATCHED".equals(r.getOutcome()) || r.getResolvedAt() != null || note.isBlank() || note.length() > 255)
      throw new BusinessException("Kiểm tra trạng thái đối soát và biên nhận.");
    r.setResolution(note);
    r.setResolvedAt(clock.instant());
  }
}
