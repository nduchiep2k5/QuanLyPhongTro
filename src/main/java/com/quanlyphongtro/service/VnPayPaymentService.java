package com.quanlyphongtro.service;

import com.quanlyphongtro.config.VnPayProperties;
import com.quanlyphongtro.entity.BillingStatement;
import com.quanlyphongtro.entity.VnPayPaymentAttempt;
import com.quanlyphongtro.enums.BillingStatementStatus;
import com.quanlyphongtro.enums.PaymentMethod;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.enums.VnPayAttemptStatus;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.BillingStatementRepository;
import com.quanlyphongtro.repository.VnPayPaymentAttemptRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;

@Service
@RequiredArgsConstructor
public class VnPayPaymentService {
  private static final String SANDBOX_URL = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
  private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter VNPAY_DATE = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
  private static final DateTimeFormatter DISPLAY_DATE =
      DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZONE);
  private static final BigDecimal VNPAY_UNIT = new BigDecimal("100");

  private final BillingStatementRepository statements;
  private final VnPayPaymentAttemptRepository attempts;
  private final AccessService access;
  private final VnPayProperties properties;
  private final Clock clock;
  private final DepositService deposits;
  private final PlatformPaymentService platform;

  @Value("${app.vnpay.legacy-rent:false}")
  private boolean legacyRent;

  public boolean rentEnabled() {
    return legacyRent && enabled();
  }

  @Transactional
  public String startService(Long owner, String product, Long roomId, String coupon, String ip) {
    requireEnabled();
    var order = platform.begin(owner, product, roomId, coupon);
    return checkout(order.getReference(), toVnPayAmount(order.getAmount()), "Dich vu " + product,
        "/landlord/services", ip, order.getCreatedAt(), order.getExpiresAt());
  }

  @Value("${app.base-url:http://localhost:8080}")
  private String baseUrl;

  public record PaymentAttemptView(
      String reference,
      BigDecimal amount,
      VnPayAttemptStatus status,
      String transactionNo,
      String responseCode,
      String transactionStatus,
      Instant createdAt,
      Instant completedAt,
      String expiresAtDisplay,
      boolean active) {}

  public record ReturnView(Long statementId, boolean verified, String status, String message) {}

  public record IpnResponse(String code, String message) {}

  public boolean enabled() {
    return properties.isEnabled()
        && properties.getTmnCode() != null
        && !properties.getTmnCode().isBlank()
        && properties.getHashSecret() != null
        && !properties.getHashSecret().isBlank();
  }

  @Transactional
  public String startPayment(Long statementId, Long tenantId, String remoteAddress) {
    if (!rentEnabled()) throw new BusinessException("Vui lòng dùng VietQR hoặc trả trực tiếp.");
    access.role(tenantId, Role.TENANT);
    BillingStatement statement = statements.lockById(statementId).orElseThrow(AccessService::missing);
    requireTenant(statement, tenantId);
    if (statement.getStatus() != BillingStatementStatus.ISSUED || statement.getPaidAt() != null)
      throw new BusinessException("Chỉ thanh toán được bảng kê đã phát hành và chưa thanh toán.");

    BigDecimal amount = statement.getTotalAmount();
    if (amount == null || amount.signum() <= 0)
      throw new BusinessException("Số tiền bảng kê phải lớn hơn 0 để thanh toán qua VNPAY.");
    long vnpAmount = toVnPayAmount(amount);
    Instant now = clock.instant();
    var pending = attempts.findTopByStatementIdAndStatusOrderByCreatedAtDesc(
        statementId, VnPayAttemptStatus.PENDING);
    if (pending.isPresent() && pending.get().getExpiresAt().isAfter(now))
      throw new BusinessException(
          "Bảng kê đang có lần thanh toán VNPAY còn hiệu lực đến "
              + displayTime(pending.get().getExpiresAt())
              + ". Nếu đã đóng trang VNPAY, hãy tải lại bảng kê sau thời điểm này để thanh toán lại. "
              + "Nếu đã xác nhận thanh toán ở ngân hàng, vui lòng chờ IPN và không thanh toán thêm.");
    pending.ifPresent(attempt -> {
      attempt.setStatus(VnPayAttemptStatus.EXPIRED);
      attempt.setCompletedAt(now);
      attempts.save(attempt);
    });

    String reference = UUID.randomUUID().toString().replace("-", "");
    var attempt = new VnPayPaymentAttempt();
    attempt.setStatement(statement);
    attempt.setReference(reference);
    attempt.setAmount(amount);
    attempt.setStatus(VnPayAttemptStatus.PENDING);
    attempt.setExpiresAt(now.plusSeconds(15 * 60));
    attempts.saveAndFlush(attempt);

    return checkout(reference, vnpAmount, orderInfo(statement), "/tenant/billing/vnpay-return",
        remoteAddress, now, attempt.getExpiresAt());
  }

  @Transactional
  public String startDeposit(Long id, Long tenantId, String remoteAddress) {
    if (!rentEnabled()) throw new BusinessException("Vui lòng dùng VietQR hoặc trả trực tiếp.");
    var attempt = deposits.checkout(id, tenantId);
    return checkout(attempt.getReference(), toVnPayAmount(attempt.getAmount()),
        "Dat coc phong " + id, "/tenant/deposits", remoteAddress,
        attempt.getCreatedAt(), attempt.getExpiresAt());
  }

  private String checkout(String reference, long vnpAmount, String order, String returnPath,
      String remoteAddress, Instant now, Instant expiry) {
    Map<String, String> parameters = new LinkedHashMap<>();
    parameters.put("vnp_Version", "2.1.0");
    parameters.put("vnp_Command", "pay");
    parameters.put("vnp_TmnCode", properties.getTmnCode());
    parameters.put("vnp_Amount", Long.toString(vnpAmount));
    parameters.put("vnp_CurrCode", "VND");
    parameters.put("vnp_TxnRef", reference);
    parameters.put("vnp_OrderInfo", order);
    parameters.put("vnp_OrderType", "other");
    parameters.put("vnp_Locale", "vn");
    parameters.put("vnp_ReturnUrl", absoluteUrl(returnPath));
    parameters.put("vnp_IpAddr", normalizeIp(remoteAddress));
    parameters.put("vnp_CreateDate", VNPAY_DATE.format(LocalDateTime.ofInstant(now, ZONE)));
    parameters.put("vnp_ExpireDate", VNPAY_DATE.format(LocalDateTime.ofInstant(expiry, ZONE)));
    String signedData = VnPaySignature.canonical(parameters);
    String signature = VnPaySignature.sign(parameters, properties.getHashSecret());
    return SANDBOX_URL + "?" + signedData + "&vnp_SecureHash=" + signature;
  }

  @Transactional
  public IpnResponse handleIpn(MultiValueMap<String, String> requestParameters) {
    Map<String, String> data = singleVnPayValues(requestParameters);
    if (data == null || !VnPaySignature.verify(data, properties.getHashSecret()))
      return new IpnResponse("97", "Invalid signature");
    if (!enabled() || !properties.getTmnCode().equals(data.get("vnp_TmnCode")))
      return new IpnResponse("97", "Invalid merchant");

    String reference = data.get("vnp_TxnRef");
    if (reference == null || reference.isBlank()) return new IpnResponse("01", "Order not found");
    if (reference.startsWith("DV")) return platform.ipn(reference, data);
    if (reference.startsWith("DC")) {
      Instant paidAt;
      try {
        paidAt = paymentTime(data.get("vnp_PayDate"), clock.instant());
      } catch (DateTimeParseException ex) {
        return new IpnResponse("99", "Invalid payment date");
      }
      return deposits.ipn(reference, data, paidAt);
    }
    VnPayPaymentAttempt found = attempts.findByReference(reference).orElse(null);
    if (found == null) return new IpnResponse("01", "Order not found");

    BillingStatement statement = statements.lockById(found.getStatement().getId()).orElse(null);
    if (statement == null) return new IpnResponse("01", "Order not found");
    VnPayPaymentAttempt attempt = attempts.lockById(found.getId()).orElse(null);
    if (attempt == null || !attempt.getReference().equals(reference))
      return new IpnResponse("01", "Order not found");
    if (attempt.getIpnProcessedAt() != null)
      return new IpnResponse("02", "Order already confirmed");

    long incomingAmount;
    try {
      incomingAmount = Long.parseLong(data.getOrDefault("vnp_Amount", ""));
    } catch (NumberFormatException invalidAmount) {
      return new IpnResponse("04", "Invalid amount");
    }
    if (incomingAmount != toVnPayAmount(attempt.getAmount())
        || statement.getTotalAmount() == null
        || incomingAmount != toVnPayAmount(statement.getTotalAmount()))
      return new IpnResponse("04", "Invalid amount");

    String responseCode = data.get("vnp_ResponseCode");
    String transactionStatus = data.get("vnp_TransactionStatus");
    String transactionNo = data.get("vnp_TransactionNo");
    if (isBlank(responseCode) || isBlank(transactionStatus) || isBlank(transactionNo))
      return new IpnResponse("99", "Missing transaction result");

    Instant now = clock.instant();
    if (statement.getPaidAt() != null) {
      recordResult(attempt, responseCode, transactionStatus, transactionNo, now);
      attempt.setStatus(VnPayAttemptStatus.DUPLICATE);
      attempts.save(attempt);
      return new IpnResponse("02", "Invoice already paid");
    }

    boolean successful = "00".equals(responseCode) && "00".equals(transactionStatus);
    if (!successful) {
      recordResult(attempt, responseCode, transactionStatus, transactionNo, now);
      attempt.setStatus(VnPayAttemptStatus.FAILED);
      attempts.save(attempt);
      return new IpnResponse("00", "Confirm Success");
    }

    Instant paidAt;
    try {
      paidAt = paymentTime(data.get("vnp_PayDate"), now);
    } catch (DateTimeParseException invalidDate) {
      return new IpnResponse("99", "Invalid payment date");
    }
    if (statement.getStatus() != BillingStatementStatus.ISSUED
        || paidAt.isBefore(statement.getIssuedAt()))
      return new IpnResponse("99", "Invoice state cannot be updated");

    recordResult(attempt, responseCode, transactionStatus, transactionNo, now);
    attempt.setStatus(VnPayAttemptStatus.SUCCEEDED);
    statement.setPaidAt(paidAt);
    statement.setPaidAmount(statement.getTotalAmount());
    statement.setPaymentMethod(PaymentMethod.VNPAY);
    attempts.save(attempt);
    return new IpnResponse("00", "Confirm Success");
  }

  @Transactional(readOnly = true)
  public ReturnView returnResult(MultiValueMap<String, String> requestParameters, Long tenantId) {
    Map<String, String> data = singleVnPayValues(requestParameters);
    if (data == null || !VnPaySignature.verify(data, properties.getHashSecret()))
      return new ReturnView(null, false, "UNKNOWN", "Không xác minh được kết quả trả về từ VNPAY.");
    String reference = data.get("vnp_TxnRef");
    if (isBlank(reference))
      return new ReturnView(null, false, "UNKNOWN", "Không tìm thấy lần thử thanh toán.");
    VnPayPaymentAttempt attempt = attempts.findByReference(reference).orElse(null);
    if (attempt == null) return new ReturnView(null, false, "UNKNOWN", "Không tìm thấy lần thử thanh toán.");
    access.role(tenantId, Role.TENANT);
    requireTenant(attempt.getStatement(), tenantId);
    BillingStatement statement = attempt.getStatement();
    if (statement.getPaidAt() != null)
      return new ReturnView(statement.getId(), true, "PAID", "Hóa đơn đã được xác nhận thanh toán.");
    if (attempt.getStatus() == VnPayAttemptStatus.FAILED)
      return new ReturnView(statement.getId(), true, "FAILED", "Giao dịch VNPAY không thành công.");
    if (attempt.getStatus() == VnPayAttemptStatus.DUPLICATE)
      return new ReturnView(statement.getId(), true, "DUPLICATE", "Hóa đơn đã được thanh toán trước đó.");
    return new ReturnView(
        statement.getId(), true, attempt.getStatus().name(),
        "Đã quay về từ VNPAY. Hệ thống chỉ xác nhận hóa đơn sau khi nhận IPN từ máy chủ VNPAY.");
  }

  @Transactional(readOnly = true)
  public List<PaymentAttemptView> attemptsForStatement(Long statementId, Long actorId, Role role) {
    BillingStatement statement = statements.findById(statementId).orElseThrow(AccessService::missing);
    access.role(actorId, role);
    if (role == Role.LANDLORD) access.owner(statement.getTenancy().getRoom(), actorId);
    else requireTenant(statement, actorId);
    Instant now = clock.instant();
    return attempts.findByStatementIdOrderByCreatedAtDesc(statementId).stream()
        .map(attempt -> new PaymentAttemptView(
            attempt.getReference(), attempt.getAmount(), attempt.getStatus(),
            attempt.getVnpTransactionNo(), attempt.getResponseCode(), attempt.getTransactionStatus(),
            attempt.getCreatedAt(), attempt.getCompletedAt(),
            displayTime(attempt.getExpiresAt()),
            attempt.getStatus() == VnPayAttemptStatus.PENDING && attempt.getExpiresAt().isAfter(now)))
        .toList();
  }

  private String displayTime(Instant instant) {
    return DISPLAY_DATE.format(instant);
  }

  private Map<String, String> singleVnPayValues(MultiValueMap<String, String> input) {
    Map<String, String> data = new LinkedHashMap<>();
    for (var entry : input.entrySet()) {
      if (!entry.getKey().startsWith("vnp_")) continue;
      if (entry.getValue() == null || entry.getValue().size() != 1) return null;
      data.put(entry.getKey(), entry.getValue().getFirst());
    }
    return data;
  }

  private Instant paymentTime(String payDate, Instant fallback) {
    if (isBlank(payDate)) return fallback;
    return LocalDateTime.parse(payDate, VNPAY_DATE).atZone(ZONE).toInstant();
  }

  private void recordResult(
      VnPayPaymentAttempt attempt,
      String responseCode,
      String transactionStatus,
      String transactionNo,
      Instant completedAt) {
    attempt.setResponseCode(responseCode);
    attempt.setTransactionStatus(transactionStatus);
    attempt.setVnpTransactionNo(transactionNo);
    attempt.setCompletedAt(completedAt);
    attempt.setIpnProcessedAt(completedAt);
  }

  private long toVnPayAmount(BigDecimal amount) {
    try {
      return amount.multiply(VNPAY_UNIT).longValueExact();
    } catch (ArithmeticException invalidAmount) {
      throw new BusinessException("Số tiền bảng kê không hợp lệ để gửi VNPAY.");
    }
  }

  private String orderInfo(BillingStatement statement) {
    return "Thanh toan hoa don " + statement.getId() + " ky "
        + java.time.YearMonth.from(statement.getPeriodStart());
  }

  private String normalizeIp(String remoteAddress) {
    if (remoteAddress == null || remoteAddress.isBlank() || remoteAddress.length() > 45)
      throw new BusinessException("Không xác định được địa chỉ IP để thanh toán.");
    return remoteAddress;
  }

  private String absoluteUrl(String path) {
    return baseUrl.replaceAll("/+$", "") + path;
  }

  private void requireEnabled() {
    if (!enabled())
      throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "Thanh toán VNPAY Sandbox chưa được cấu hình.");
  }

  private void requireTenant(BillingStatement statement, Long tenantId) {
    if (!statement.getTenancy().getTenant().getId().equals(tenantId))
      throw AccessService.missing();
  }

  private boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
