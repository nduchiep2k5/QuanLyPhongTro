package com.quanlyphongtro.service;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.entity.BillingStatement;
import com.quanlyphongtro.entity.Listing;
import com.quanlyphongtro.entity.RentalRenewal;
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
import com.quanlyphongtro.repository.RentalRenewalRepository;
import com.quanlyphongtro.repository.TenancyRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
  private final RentalRenewalRepository renewals;

  public record ActiveTenancyView(
      Long id, String roomCode, String title, String tenantName, String address, BigDecimal rent,
      String waterMethod) {}

  public record FinalReadingView(Long id, String title, String tenantName, String meterPeriod,
      BigDecimal electricityStart, BigDecimal waterStart) {}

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
      String meterPeriod,
      boolean advanceBilling,
      boolean closingUtilities,
      boolean utilitiesAlreadyBilled,
      LocalDate requestedDueDate,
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
                  t.getRoom().getCode(),
                  t.getRequest().getTitleSnapshot(),
                  t.getTenant().getFullName(),
                  t.getRoomAddressSnapshot(),
                  t.getMonthlyRentSnapshot(),
                  listing.getWaterBillingMethod().name());
            })
        .sorted(Comparator.comparing(ActiveTenancyView::roomCode, String.CASE_INSENSITIVE_ORDER))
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
    LocalDate periodStart = period.atDay(1);
    if (statements.existsByTenancyIdAndPeriodStart(tenancyId, periodStart))
      throw new BusinessException("Kỳ này đã có bảng kê cho hồ sơ thuê.");

    var statement = new BillingStatement();
    statement.setTenancy(tenancy);
    setDraftFields(statement, period, form);
    statement.setStatus(BillingStatementStatus.DRAFT);
    return statements.saveAndFlush(statement).getId();
  }

  @Transactional(readOnly = true)
  public List<FinalReadingView> closingTenancies(Long ownerId) {
    access.role(ownerId, Role.LANDLORD);
    return tenancies.findByRoomLandlordIdAndStatusOrderByCreatedAtDesc(ownerId, TenancyStatus.COMPLETED)
        .stream().map(t -> {
          var period = closingPeriod(t);
          if (period == null) return null;
          var previous = statements.findByTenancyIdAndMeterPeriod(t.getId(), period.minusMonths(2).atDay(1));
          return new FinalReadingView(t.getId(), t.getRequest().getTitleSnapshot(),
              t.getTenant().getFullName(), period.minusMonths(1).toString(),
              previous.map(BillingStatement::getElectricityEnd).orElse(null),
              previous.map(BillingStatement::getWaterEnd).orElse(null));
        }).filter(Objects::nonNull).toList();
  }

  public Long createClosingDraft(Long tenancyId, Long ownerId, Forms.BillingDraft form) {
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    access.owner(tenancy.getRoom(), ownerId);
    var period = closingPeriod(tenancy);
    if (period == null) throw new BusinessException("Hồ sơ không có kỳ điện nước cuối còn cần lập bảng kê.");
    var statement = new BillingStatement();
    statement.setTenancy(tenancy);
    statement.setClosingUtilities(true);
    statement.setStatus(BillingStatementStatus.DRAFT);
    form.setAdvanceBilling(true);
    setDraftFields(statement, period, form);
    return statements.saveAndFlush(statement).getId();
  }

  private YearMonth closingPeriod(Tenancy tenancy) {
    if (tenancy.getStatus() != TenancyStatus.COMPLETED || tenancy.getEndDate() == null) return null;
    var last = statements.findFirstByTenancyIdAndStatusOrderByPeriodStartDesc(
        tenancy.getId(), BillingStatementStatus.ISSUED).orElse(null);
    if (last == null || !last.isAdvanceBilling()) return null;
    var readings = YearMonth.from(tenancy.getEndDate());
    if (statements.findByTenancyIdAndMeterPeriod(tenancy.getId(), readings.atDay(1)).isPresent()
        || statements.existsByTenancyIdAndPeriodStart(tenancy.getId(), readings.plusMonths(1).atDay(1))) return null;
    return readings.plusMonths(1);
  }

  public void updateDraft(Long statementId, Long ownerId, Forms.BillingDraft form) {
    Long tenancyId = statements.tenancyIdFor(statementId).orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    access.owner(tenancy.getRoom(), ownerId);
    var statement = statements.lockById(statementId).orElseThrow(AccessService::missing);
    requireDraft(statement);
    YearMonth period = parsePeriod(form.getPeriod());
    if (statement.isClosingUtilities()) {
      form.setAdvanceBilling(true);
      period = YearMonth.from(statement.getPeriodStart());
    } else {
      requireActiveOwner(tenancy, ownerId);
      validatePeriod(tenancy, period);
    }
    LocalDate periodStart = period.atDay(1);
    if (!periodStart.equals(statement.getPeriodStart())
        && statements.existsByTenancyIdAndPeriodStartAndIdNot(tenancyId, periodStart, statementId))
      throw new BusinessException("Kỳ này đã có bảng kê cho hồ sơ thuê.");
    setDraftFields(statement, period, form);
  }

  public record ReadingSuggestion(BigDecimal electricityStart, boolean advanceBilling,
      BigDecimal alreadyBilledWaterEnd) {}

  @Transactional(readOnly = true)
  public ReadingSuggestion readingSuggestion(Long tenancyId, Long owner, String requestedPeriod,
      Boolean advanceBilling) {
    var tenancy = tenancies.findById(tenancyId).orElseThrow(AccessService::missing);
    requireActiveOwner(tenancy, owner);
    var period = parsePeriod(requestedPeriod);
    validatePeriod(tenancy, period);
    var previous = statements.findByTenancyIdAndPeriodStart(tenancyId, period.minusMonths(1).atDay(1));
    boolean advance = advanceBilling != null ? advanceBilling
        : previous.map(BillingStatement::isAdvanceBilling).orElse(false);
    var alreadyBilled = advance ? previous.filter(BillingService::issuedSamePeriod) : Optional.<BillingStatement>empty();
    if (alreadyBilled.isPresent()) {
      var bill = alreadyBilled.get();
      return new ReadingSuggestion(bill.getElectricityEnd(), true, bill.getWaterEnd());
    }
    return new ReadingSuggestion(previousElectricity(tenancyId, meterPeriod(period, advance)), advance, null);
  }

  private static boolean issuedSamePeriod(BillingStatement statement) {
    return !statement.isAdvanceBilling() && statement.getStatus() == BillingStatementStatus.ISSUED;
  }

  private static YearMonth meterPeriod(YearMonth period, boolean advance) {
    return advance ? period.minusMonths(1) : period;
  }

  private BigDecimal previousElectricity(Long tenancyId, YearMonth meterPeriod) {
    return statements.findByTenancyIdAndMeterPeriod(tenancyId, meterPeriod.minusMonths(1).atDay(1))
        .map(BillingStatement::getElectricityEnd).orElse(null);
  }

  private void setDraftFields(BillingStatement statement, YearMonth period, Forms.BillingDraft form) {
    var tenancy = statement.getTenancy();
    var readingsPeriod = meterPeriod(period, form.isAdvanceBilling());
    Long tenancyId = tenancy.getId();
    if (!form.isAdvanceBilling()
        && statements.findByTenancyIdAndPeriodStart(tenancyId, period.minusMonths(1).atDay(1))
            .filter(BillingStatement::isAdvanceBilling).isPresent())
      throw new BusinessException("Kỳ trước đã thu tiền phòng đầu tháng. Hãy tiếp tục cách này để thu điện nước tháng trước.");
    if (form.isAdvanceBilling() && !statement.isClosingUtilities()
        && statements.findByTenancyIdAndPeriodStart(tenancyId, period.plusMonths(1).atDay(1))
            .filter(next -> !next.isAdvanceBilling()).isPresent())
      throw new BusinessException("Kỳ tiếp theo đã lập theo cách thu cùng kỳ. Cần giữ cách thu để không bỏ sót chỉ số.");
    var duplicate = statements.findByTenancyIdAndMeterPeriod(tenancyId, readingsPeriod.atDay(1))
        .filter(existing -> !Objects.equals(existing.getId(), statement.getId()));
    boolean alreadyBilled = duplicate.filter(BillingService::issuedSamePeriod).isPresent()
        && form.isAdvanceBilling() && !statement.isClosingUtilities();
    if (duplicate.isPresent() && !alreadyBilled)
      throw new BusinessException("Chỉ số kỳ " + readingsPeriod + " đã có trong bảng kê khác của hồ sơ.");
    LocalDate requestedDueDate = form.getRequestedDueDate();
    if (requestedDueDate != null && (requestedDueDate.isBefore(period.atDay(1))
        || requestedDueDate.getYear() > 9999))
      throw new BusinessException("Hạn thanh toán phải từ ngày đầu kỳ bảng kê trở đi.");
    BigDecimal electricityStart = form.getElectricityStart();
    BigDecimal electricityEnd = form.getElectricityEnd();
    BigDecimal waterStart = form.getWaterStart();
    BigDecimal waterEnd = form.getWaterEnd();
    if (alreadyBilled) {
      electricityEnd = duplicate.get().getElectricityEnd();
      electricityStart = electricityEnd;
      waterEnd = duplicate.get().getWaterEnd();
      waterStart = waterEnd;
    }
    if (electricityStart == null) electricityStart = previousElectricity(tenancyId, readingsPeriod);
    validateReadings(tenancy, electricityStart, electricityEnd, waterStart, waterEnd, form.getWaterPersonCount());
    if (readingsPeriod.isBefore(YearMonth.from(tenancy.getActualStartDate()))
        && (electricityStart.compareTo(electricityEnd) != 0 || waterStart.compareTo(waterEnd) != 0))
      throw new BusinessException("Kỳ trước khi nhận phòng chỉ dùng để ghi chỉ số bàn giao. Hãy nhập chỉ số đầu và cuối bằng nhau.");
    statement.setPeriodStart(period.atDay(1));
    statement.setMeterPeriod(alreadyBilled ? null : readingsPeriod.atDay(1));
    statement.setAdvanceBilling(form.isAdvanceBilling());
    statement.setRequestedDueDate(requestedDueDate);
    statement.setElectricityStart(electricityStart);
    statement.setElectricityEnd(electricityEnd);
    statement.setWaterStart(waterStart);
    statement.setWaterEnd(waterEnd);
    statement.setWaterPersonCount(form.getWaterPersonCount());
  }

  private BigDecimal monthlyRent(Tenancy tenancy, YearMonth month) {
    var rates = renewals.findByTenancyIdOrderByIdDesc(tenancy.getId()).stream()
        .filter(r -> r.getState() == RentalRenewal.State.SIGNED && !r.getStartsOn().isAfter(month.atEndOfMonth()))
        .sorted(Comparator.comparing(RentalRenewal::getStartsOn)).toList();
    BigDecimal weighted = BigDecimal.ZERO;
    BigDecimal rate = tenancy.getMonthlyRentSnapshot();
    LocalDate from = month.atDay(1);
    for (var change : rates) {
      if (change.getStartsOn().isAfter(from)) {
        long days = java.time.temporal.ChronoUnit.DAYS.between(from, change.getStartsOn());
        weighted = weighted.add(rate.multiply(BigDecimal.valueOf(days)));
        from = change.getStartsOn();
      }
      rate = change.getMonthlyRent();
    }
    long days = java.time.temporal.ChronoUnit.DAYS.between(from, month.atEndOfMonth().plusDays(1));
    return weighted.add(rate.multiply(BigDecimal.valueOf(days)))
        .divide(BigDecimal.valueOf(month.lengthOfMonth()), 2, RoundingMode.HALF_UP);
  }

  private MoneyBreakdown calculateStatement(BillingStatement statement, Listing listing) {
    boolean closing = statement.isClosingUtilities();
    var method = listing.getWaterBillingMethod();
    var waterRate = closing && method == WaterBillingMethod.PER_PERSON ? BigDecimal.ZERO : listing.getWaterUnitPrice();
    return calculate(closing ? BigDecimal.ZERO
            : monthlyRent(statement.getTenancy(), YearMonth.from(statement.getPeriodStart())),
        listing.getElectricityUnitPrice(), waterRate, closing ? BigDecimal.ZERO : listing.getServiceFee(),
        method, statement.getElectricityStart(), statement.getElectricityEnd(),
        statement.getWaterStart(), statement.getWaterEnd(), statement.getWaterPersonCount());
  }

  public void issue(Long statementId, Long ownerId) {
    Long tenancyId = statements.tenancyIdFor(statementId).orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    access.owner(tenancy.getRoom(), ownerId);
    var statement = statements.lockById(statementId).orElseThrow(AccessService::missing);
    requireDraft(statement);
    if (!statement.isClosingUtilities()) requireActiveOwner(tenancy, ownerId);
    var listing = listings.findByRoomId(tenancy.getRoom().getId()).orElseThrow(AccessService::missing);
    MoneyBreakdown money = calculateStatement(statement, listing);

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
    var period = YearMonth.from(statement.getPeriodStart());
    var defaultDue = (statement.isAdvanceBilling() ? period : period.plusMonths(1)).atDay(5);
    if (statement.isClosingUtilities() && money.totalAmount().signum() == 0)
      throw new BusinessException("Không có tiền điện nước cần thu ở kỳ trả phòng.");
    statement.setDueDate(statement.getRequestedDueDate() == null ? defaultDue : statement.getRequestedDueDate());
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
      money = calculateStatement(statement, listing);
    }
    String paymentStatus = paymentStatus(statement, RentalService.today());
    return new StatementView(
        statement.getId(), statement.getTenancy().getId(),
        statement.getTenancy().getRequest().getTitleSnapshot(),
        statement.getTenancy().getTenant().getFullName(), statement.getTenancy().getRoomAddressSnapshot(),
        YearMonth.from(statement.getPeriodStart()).toString(),
        meterPeriod(YearMonth.from(statement.getPeriodStart()), statement.isAdvanceBilling()).toString(),
        statement.isAdvanceBilling(), statement.isClosingUtilities(), statement.getMeterPeriod() == null,
        statement.getRequestedDueDate(), statement.getDueDate(), paymentStatus,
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
