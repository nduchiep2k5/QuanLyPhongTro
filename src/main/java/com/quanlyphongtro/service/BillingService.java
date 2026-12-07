package com.quanlyphongtro.service;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.entity.BillingStatement;
import com.quanlyphongtro.entity.Listing;
import com.quanlyphongtro.entity.Tenancy;
import com.quanlyphongtro.enums.BillingStatementStatus;
import com.quanlyphongtro.enums.PaymentMethod;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.enums.TenancyStatus;
import com.quanlyphongtro.enums.WaterBillingMethod;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.BillingStatementRepository;
import com.quanlyphongtro.repository.ListingRepository;
import com.quanlyphongtro.repository.RoomRepository;
import com.quanlyphongtro.repository.TenancyRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class BillingService {
  private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
  private static final BigDecimal MAX_MONEY = new BigDecimal("999999999999.99");

  private final TenancyRepository tenancies;
  private final ListingRepository listings;
  private final RoomRepository rooms;
  private final BillingStatementRepository statements;
  private final AccessService access;

  public record ActiveTenancyView(
      Long id, String title, String tenantName, String address, BigDecimal rent, String waterMethod) {}

  public record BillingRoomView(Long id, String label) {}

  public record MoneyBreakdown(
      BigDecimal rentUnitPrice,
      BigDecimal rentAmount,
      BigDecimal electricityUnitPrice,
      BigDecimal electricityAmount,
      WaterBillingMethod waterBillingMethod,
      BigDecimal waterUnitPrice,
      BigDecimal waterAmount,
      BigDecimal serviceFeeUnitPrice,
      BigDecimal serviceFeeAmount,
      BigDecimal totalAmount) {}

  public record StatementView(
      Long id,
      Long tenancyId,
      String title,
      String tenantName,
      String address,
      String period,
      LocalDate dueDate,
      String status,
      BigDecimal electricityStart,
      BigDecimal electricityEnd,
      BigDecimal electricityUsage,
      BigDecimal electricityUnitPrice,
      BigDecimal electricityAmount,
      BigDecimal waterStart,
      BigDecimal waterEnd,
      BigDecimal waterUsage,
      int waterPersonCount,
      String waterBillingMethod,
      BigDecimal waterUnitPrice,
      BigDecimal waterAmount,
      BigDecimal rentUnitPrice,
      BigDecimal rentAmount,
      BigDecimal serviceFeeUnitPrice,
      BigDecimal serviceFeeAmount,
      BigDecimal totalAmount,
      Instant issuedAt,
      String issuedAtDisplay,
      Instant paidAt,
      String paidAtDisplay,
      BigDecimal paidAmount,
      String paymentMethod,
      String receivedBy,
      boolean owner) {}

  @Transactional(readOnly = true)
  public List<ActiveTenancyView> activeTenancies(Long ownerId) {
    access.role(ownerId, Role.LANDLORD);
    return tenancies
        .findByRoomLandlordIdAndStatusOrderByCreatedAtDesc(ownerId, TenancyStatus.ACTIVE)
        .stream()
        .map(
            t -> {
              Listing listing = listings.findByRoomId(t.getRoom().getId()).orElseThrow();
              return new ActiveTenancyView(
                  t.getId(),
                  t.getRequest().getTitleSnapshot(),
                  t.getTenant().getFullName(),
                  t.getRoomAddressSnapshot(),
                  t.getMonthlyRentSnapshot(),
                  listing.getWaterBillingMethod().name());
            })
        .toList();
  }

  @Transactional(readOnly = true)
  public List<StatementView> ownerStatements(
      Long ownerId, Long roomId, String period, String status) {
    access.role(ownerId, Role.LANDLORD);
    if (roomId != null) {
      var room = rooms.findById(roomId).orElseThrow(AccessService::missing);
      access.owner(room, ownerId);
    }
    YearMonth selectedPeriod = parseOptionalPeriod(period);
    if (status != null && !status.isBlank()
        && !List.of("DRAFT", "PAID", "UNPAID", "OVERDUE").contains(status))
      throw new BusinessException("Trạng thái lọc bảng kê không hợp lệ.");
    return statements.findByTenancyRoomLandlordIdOrderByPeriodStartDescCreatedAtDesc(ownerId)
        .stream()
        .filter(s -> roomId == null || s.getTenancy().getRoom().getId().equals(roomId))
        .filter(s -> selectedPeriod == null || YearMonth.from(s.getPeriodStart()).equals(selectedPeriod))
        .filter(s -> status == null || status.isBlank()
            || paymentStatus(s, RentalService.today()).equals(status))
        .map(s -> toView(s, true))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<BillingRoomView> billingRooms(Long ownerId) {
    access.role(ownerId, Role.LANDLORD);
    return rooms.findByLandlordIdOrderByCreatedAtDesc(ownerId).stream()
        .map(room -> new BillingRoomView(room.getId(), room.getCode() + " · " + room.getAddressLine()))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<StatementView> tenantStatements(Long tenantId) {
    access.role(tenantId, Role.TENANT);
    return statements
        .findByTenancyTenantIdAndStatusOrderByPeriodStartDescCreatedAtDesc(
            tenantId, BillingStatementStatus.ISSUED)
        .stream()
        .map(s -> toView(s, false))
        .toList();
  }

  @Transactional(readOnly = true)
  public StatementView view(Long statementId, Long actorId, Role routeRole) {
    var statement = statements.findById(statementId).orElseThrow(AccessService::missing);
    requireParticipant(statement.getTenancy(), actorId, routeRole);
    if (!isOwner(statement.getTenancy(), actorId) && statement.getStatus() != BillingStatementStatus.ISSUED)
      throw AccessService.missing();
    return toView(statement, routeRole == Role.LANDLORD);
  }

  public Long createDraft(Long tenancyId, Long ownerId, Forms.BillingDraft form) {
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    requireActiveOwner(tenancy, ownerId);
    YearMonth period = parsePeriod(form.getPeriod());
    validatePeriod(tenancy, period);
    validateReadings(tenancy, form.getElectricityStart(), form.getElectricityEnd(),
        form.getWaterStart(), form.getWaterEnd(), form.getWaterPersonCount());
    LocalDate periodStart = period.atDay(1);
    if (statements.existsByTenancyIdAndPeriodStart(tenancyId, periodStart))
      throw new BusinessException("Kỳ này đã có bảng kê cho hồ sơ thuê.");

    var statement = new BillingStatement();
    statement.setTenancy(tenancy);
    statement.setPeriodStart(periodStart);
    statement.setElectricityStart(form.getElectricityStart());
    statement.setElectricityEnd(form.getElectricityEnd());
    statement.setWaterStart(form.getWaterStart());
    statement.setWaterEnd(form.getWaterEnd());
    statement.setWaterPersonCount(form.getWaterPersonCount());
    statement.setStatus(BillingStatementStatus.DRAFT);
    return statements.saveAndFlush(statement).getId();
  }

  public void updateDraft(Long statementId, Long ownerId, Forms.BillingDraft form) {
    Long tenancyId = statements.tenancyIdFor(statementId).orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    requireActiveOwner(tenancy, ownerId);
    var statement = statements.lockById(statementId).orElseThrow(AccessService::missing);
    requireDraft(statement);
    YearMonth period = parsePeriod(form.getPeriod());
    validatePeriod(tenancy, period);
    LocalDate periodStart = period.atDay(1);
    if (!periodStart.equals(statement.getPeriodStart())
        && statements.existsByTenancyIdAndPeriodStartAndIdNot(tenancyId, periodStart, statementId))
      throw new BusinessException("Kỳ này đã có bảng kê cho hồ sơ thuê.");
    validateReadings(tenancy, form.getElectricityStart(), form.getElectricityEnd(),
        form.getWaterStart(), form.getWaterEnd(), form.getWaterPersonCount());
    statement.setPeriodStart(periodStart);
    statement.setElectricityStart(form.getElectricityStart());
    statement.setElectricityEnd(form.getElectricityEnd());
    statement.setWaterStart(form.getWaterStart());
    statement.setWaterEnd(form.getWaterEnd());
    statement.setWaterPersonCount(form.getWaterPersonCount());
  }

  public void issue(Long statementId, Long ownerId) {
    Long tenancyId = statements.tenancyIdFor(statementId).orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    requireActiveOwner(tenancy, ownerId);
    var statement = statements.lockById(statementId).orElseThrow(AccessService::missing);
    requireDraft(statement);
    var listing = listings.findByRoomId(tenancy.getRoom().getId()).orElseThrow(AccessService::missing);
    MoneyBreakdown money = calculate(
        tenancy.getMonthlyRentSnapshot(), listing.getElectricityUnitPrice(),
        listing.getWaterUnitPrice(), listing.getServiceFee(), listing.getWaterBillingMethod(),
        statement.getElectricityStart(), statement.getElectricityEnd(),
        statement.getWaterStart(), statement.getWaterEnd(), statement.getWaterPersonCount());

    statement.setWaterBillingMethod(money.waterBillingMethod());
    statement.setRentUnitPrice(money.rentUnitPrice());
    statement.setRentAmount(money.rentAmount());
    statement.setElectricityUnitPrice(money.electricityUnitPrice());
    statement.setElectricityAmount(money.electricityAmount());
    statement.setWaterUnitPrice(money.waterUnitPrice());
    statement.setWaterAmount(money.waterAmount());
    statement.setServiceFeeUnitPrice(money.serviceFeeUnitPrice());
    statement.setServiceFeeAmount(money.serviceFeeAmount());
    statement.setTotalAmount(money.totalAmount());
    statement.setIssuedAt(Instant.now());
    statement.setDueDate(YearMonth.from(statement.getPeriodStart()).plusMonths(1).atDay(5));
    statement.setStatus(BillingStatementStatus.ISSUED);
  }

  public void confirmCashPayment(
      Long statementId, Long ownerId, LocalDateTime localPaidAt, BigDecimal amount) {
    Long tenancyId = statements.tenancyIdFor(statementId).orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    access.owner(tenancy.getRoom(), ownerId);
    var statement = statements.lockById(statementId).orElseThrow(AccessService::missing);
    if (statement.getStatus() != BillingStatementStatus.ISSUED)
      throw new BusinessException("Chỉ xác nhận thu tiền cho bảng kê đã phát hành.");
    if (statement.getPaidAt() != null)
      throw new BusinessException("Bảng kê này đã được xác nhận thu tiền.");
    if (localPaidAt == null || amount == null)
      throw new BusinessException("Cần nhập thời gian và số tiền đã thu.");
    Instant paidAt = localPaidAt.atZone(ZONE).toInstant();
    if (paidAt.isAfter(Instant.now()))
      throw new BusinessException("Thời gian thu tiền không được ở tương lai.");
    if (paidAt.isBefore(statement.getIssuedAt()))
      throw new BusinessException("Thời gian thu tiền không thể trước lúc phát hành bảng kê.");
    if (amount.compareTo(statement.getTotalAmount()) != 0)
      throw new BusinessException("Số tiền thu phải bằng tổng tiền của bảng kê.");
    statement.setPaidAt(paidAt);
    statement.setPaidAmount(amount.setScale(2, RoundingMode.HALF_UP));
    statement.setPaymentMethod(PaymentMethod.CASH);
    statement.setReceivedBy(access.role(ownerId, Role.LANDLORD));
  }

  public static MoneyBreakdown calculate(
      BigDecimal rent,
      BigDecimal electricityRate,
      BigDecimal waterRate,
      BigDecimal serviceFee,
      WaterBillingMethod waterMethod,
      BigDecimal electricityStart,
      BigDecimal electricityEnd,
      BigDecimal waterStart,
      BigDecimal waterEnd,
      int waterPersonCount) {
    if (waterMethod == null || electricityRate == null || waterRate == null || rent == null || serviceFee == null)
      throw new BusinessException("Thiếu đơn giá hoặc phương thức tính để lập bảng kê.");
    if (electricityEnd.compareTo(electricityStart) < 0 || waterEnd.compareTo(waterStart) < 0)
      throw new BusinessException("Chỉ số cuối kỳ không được nhỏ hơn chỉ số đầu kỳ.");
    if (waterMethod == WaterBillingMethod.PER_PERSON && waterPersonCount < 1)
      throw new BusinessException("Số người tính tiền nước phải lớn hơn 0.");
    BigDecimal electricity = money(electricityEnd.subtract(electricityStart).multiply(electricityRate));
    BigDecimal waterBase = waterMethod == WaterBillingMethod.PER_PERSON
        ? BigDecimal.valueOf(waterPersonCount)
        : waterEnd.subtract(waterStart);
    BigDecimal water = money(waterBase.multiply(waterRate));
    BigDecimal rentMoney = money(rent);
    BigDecimal serviceMoney = money(serviceFee);
    BigDecimal total = money(rentMoney.add(electricity).add(water).add(serviceMoney));
    return new MoneyBreakdown(
        money(rent),
        rentMoney,
        money(electricityRate),
        electricity,
        waterMethod,
        money(waterRate),
        water,
        money(serviceFee),
        serviceMoney,
        total);
  }

  private StatementView toView(BillingStatement statement, boolean owner) {
    boolean issued = statement.getStatus() == BillingStatementStatus.ISSUED;
    MoneyBreakdown money;
    if (issued) {
      money = new MoneyBreakdown(
          statement.getRentUnitPrice(), statement.getRentAmount(), statement.getElectricityUnitPrice(),
          statement.getElectricityAmount(), statement.getWaterBillingMethod(), statement.getWaterUnitPrice(),
          statement.getWaterAmount(), statement.getServiceFeeUnitPrice(), statement.getServiceFeeAmount(),
          statement.getTotalAmount());
    } else {
      Listing listing = listings.findByRoomId(statement.getTenancy().getRoom().getId())
          .orElseThrow(AccessService::missing);
      money = calculate(
          statement.getTenancy().getMonthlyRentSnapshot(), listing.getElectricityUnitPrice(),
          listing.getWaterUnitPrice(), listing.getServiceFee(), listing.getWaterBillingMethod(),
          statement.getElectricityStart(), statement.getElectricityEnd(), statement.getWaterStart(),
          statement.getWaterEnd(), statement.getWaterPersonCount());
    }
    String paymentStatus = paymentStatus(statement, RentalService.today());
    return new StatementView(
        statement.getId(), statement.getTenancy().getId(),
        statement.getTenancy().getRequest().getTitleSnapshot(),
        statement.getTenancy().getTenant().getFullName(), statement.getTenancy().getRoomAddressSnapshot(),
        YearMonth.from(statement.getPeriodStart()).toString(), statement.getDueDate(), paymentStatus,
        statement.getElectricityStart(), statement.getElectricityEnd(),
        statement.getElectricityEnd().subtract(statement.getElectricityStart()), money.electricityUnitPrice(),
        money.electricityAmount(), statement.getWaterStart(), statement.getWaterEnd(),
        statement.getWaterEnd().subtract(statement.getWaterStart()), statement.getWaterPersonCount(),
        money.waterBillingMethod().name(), money.waterUnitPrice(), money.waterAmount(),
        money.rentUnitPrice(), money.rentAmount(), money.serviceFeeUnitPrice(), money.serviceFeeAmount(),
        money.totalAmount(), statement.getIssuedAt(), displayTime(statement.getIssuedAt()),
        statement.getPaidAt(), displayTime(statement.getPaidAt()),
        statement.getPaidAmount(), statement.getPaymentMethod() == null ? null : statement.getPaymentMethod().name(),
        statement.getReceivedBy() == null ? null : statement.getReceivedBy().getFullName(),
        owner);
  }

  private String displayTime(Instant time) {
    return time == null ? null : DISPLAY_TIME.format(time.atZone(ZONE));
  }

  public static String paymentStatus(BillingStatement statement, LocalDate today) {
    if (statement.getStatus() == BillingStatementStatus.DRAFT) return "DRAFT";
    if (statement.getPaidAt() != null) return "PAID";
    return statement.getDueDate().isBefore(today) ? "OVERDUE" : "UNPAID";
  }

  private YearMonth parseOptionalPeriod(String period) {
    if (period == null || period.isBlank()) return null;
    try {
      return YearMonth.parse(period);
    } catch (DateTimeParseException e) {
      throw new BusinessException("Kỳ lọc phải có định dạng tháng-năm hợp lệ.");
    }
  }

  private void requireActiveOwner(Tenancy tenancy, Long ownerId) {
    access.owner(tenancy.getRoom(), ownerId);
    if (tenancy.getStatus() != TenancyStatus.ACTIVE)
      throw new BusinessException("Chỉ lập bảng kê cho hồ sơ thuê đang hoạt động.");
  }

  private void requireParticipant(Tenancy tenancy, Long actorId, Role routeRole) {
    access.role(actorId, routeRole);
    if (routeRole == Role.LANDLORD) access.owner(tenancy.getRoom(), actorId);
    else if (!tenancy.getTenant().getId().equals(actorId)) throw AccessService.forbidden();
  }

  private boolean isOwner(Tenancy tenancy, Long actorId) {
    return tenancy.getRoom().getLandlord().getId().equals(actorId);
  }

  private void requireDraft(BillingStatement statement) {
    if (statement.getStatus() != BillingStatementStatus.DRAFT)
      throw new BusinessException("Bảng kê đã phát hành và không thể sửa.");
  }

  private void validateReadings(
      Tenancy tenancy,
      BigDecimal electricityStart,
      BigDecimal electricityEnd,
      BigDecimal waterStart,
      BigDecimal waterEnd,
      int waterPersonCount) {
    if (electricityStart == null || electricityEnd == null || waterStart == null || waterEnd == null
        || electricityStart.signum() < 0 || electricityEnd.signum() < 0
        || waterStart.signum() < 0 || waterEnd.signum() < 0)
      throw new BusinessException("Cần nhập các chỉ số điện, nước không âm.");
    if (electricityEnd.compareTo(electricityStart) < 0 || waterEnd.compareTo(waterStart) < 0)
      throw new BusinessException("Chỉ số cuối kỳ không được nhỏ hơn chỉ số đầu kỳ.");
    if (waterPersonCount < 1 || waterPersonCount > tenancy.getRoom().getMaxOccupants())
      throw new BusinessException("Số người tính tiền nước phải từ 1 đến sức chứa của phòng.");
    if (scale(electricityStart) > 3 || scale(electricityEnd) > 3
        || scale(waterStart) > 3 || scale(waterEnd) > 3)
      throw new BusinessException("Chỉ số công tơ chỉ hỗ trợ tối đa 3 chữ số thập phân.");
  }

  private void validatePeriod(Tenancy tenancy, YearMonth period) {
    YearMonth current = YearMonth.from(RentalService.today());
    YearMonth started = YearMonth.from(tenancy.getActualStartDate());
    if (period.isAfter(current) || period.isBefore(started))
      throw new BusinessException("Kỳ tính tiền phải từ tháng nhận phòng đến tháng hiện tại.");
  }

  private YearMonth parsePeriod(String value) {
    try {
      return YearMonth.parse(value);
    } catch (DateTimeParseException | NullPointerException e) {
      throw new BusinessException("Kỳ tính tiền không hợp lệ.");
    }
  }

  private static int scale(BigDecimal value) {
    return Math.max(0, value.stripTrailingZeros().scale());
  }

  private static BigDecimal money(BigDecimal value) {
    BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
    if (rounded.signum() < 0 || rounded.compareTo(MAX_MONEY) > 0)
      throw new BusinessException("Khoản tiền vượt giới hạn lưu trữ của bảng kê.");
    return rounded;
  }
}
