package com.quanlyphongtro.service;

import com.quanlyphongtro.dto.PeriodChart;
import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.repository.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class PlatformDashboard {
  private final AccessService access;
  private final AccountRepository accounts;
  private final OwnerPlanRepository plans;
  private final ServiceOrderRepository orders;
  private final ServiceCouponRepository coupons;
  private final ListingPromotionRepository promotions;
  private final PlanService catalog;
  private final BillingStatementRepository bills;
  private final Clock clock;

  public record Member(Long id, String name, String plan, long used, int limit, Instant expires,
      boolean expiring) {}

  public record Ad(Long roomId, String room, Instant featured, Instant vip, Instant premium,
      Instant bumped) {}

  public record Report(List<Member> members, Map<String,Long> counts, List<ServiceOrder> orders,
      List<ServiceCoupon> coupons, List<Ad> ads, BigDecimal today, BigDecimal month, BigDecimal year,
      BigDecimal total, BigDecimal review, long reviewCount, PeriodChart revenue) {}

  public Member member(Long id) {
    return member(access.role(id, Role.LANDLORD));
  }

  private Member member(Account owner) {
    var p = plans.findByOwnerId(owner.getId()).orElse(null);
    var now = clock.instant();
    boolean active = p != null && p.getExpiresAt().isAfter(now);
    return new Member(owner.getId(), owner.getFullName(), active ? p.getProduct() : "FREE",
        catalog.usage(owner.getId()), active ? p.getRoomLimit() : catalog.offer("FREE").roomLimit(),
        p == null ? null : p.getExpiresAt(), active && !p.getExpiresAt().isAfter(now.plus(Duration.ofDays(7))));
  }

  public List<ServiceOrder> history(Long id) {
    access.role(id, Role.LANDLORD);
    return orders.findByOwnerIdOrderByIdDesc(id);
  }

  public List<ServiceOrder> adminOrders(Long id) {
    access.role(id, Role.ADMIN);
    return orders.findAllByOrderByIdDesc();
  }

  public PeriodChart adminRevenue(Long id) {
    return revenue(adminOrders(id), LocalDate.now(clock));
  }

  public record Month(String period, BigDecimal rentPaid, BigDecimal feesPaid, BigDecimal outstanding) {
    Month plus(Month other) {
      return new Month(period, rentPaid.add(other.rentPaid), feesPaid.add(other.feesPaid),
          outstanding.add(other.outstanding));
    }
  }

  public Collection<Month> monthly(Long id) {
    access.role(id, Role.LANDLORD);
    if (catalog.active(id).isEmpty()) return List.of();
    var months = new TreeMap<String,Month>(Comparator.reverseOrder());
    for (var bill : bills.findByTenancyRoomLandlordIdOrderByPeriodStartDescCreatedAtDesc(id)) {
      if (bill.getIssuedAt() == null) continue;
      String key = YearMonth.from(bill.getPeriodStart()).toString();
      var zero = BigDecimal.ZERO;
      var row = bill.getPaidAt() == null ? new Month(key, zero, zero, bill.getTotalAmount())
          : new Month(key, bill.getRentAmount(), bill.getPaidAmount().subtract(bill.getRentAmount()), zero);
      months.merge(key, row, Month::plus);
    }
    return months.values();
  }

  public List<Ad> advertising(Long id) {
    access.role(id, Role.LANDLORD);
    return promotions.findByRoomLandlordId(id).stream().map(this::advert).toList();
  }

  private Ad advert(ListingPromotion p) {
    return new Ad(p.getRoom().getId(), p.getRoom().getCode(), p.getFeaturedUntil(), p.getVipUntil(),
        p.getPremiumUntil(), p.getBumpedAt());
  }

  public Report admin(Long id) {
    access.role(id, Role.ADMIN);
    var members = accounts.findAllByOrderByCreatedAtDesc().stream()
        .filter(a -> a.getRole() == Role.LANDLORD).map(this::member).toList();
    var counts = new LinkedHashMap<String,Long>();
    members.forEach(m -> counts.merge(m.plan(), 1L, Long::sum));
    var ads = promotions.findAll().stream().map(this::advert).toList();
    var all = orders.findAllByOrderByIdDesc();
    var date = LocalDate.now(clock);
    BigDecimal today = BigDecimal.ZERO, month = BigDecimal.ZERO, year = BigDecimal.ZERO,
        total = BigDecimal.ZERO, review = BigDecimal.ZERO;
    long reviewCount = 0;
    for (var o : all) {
      if ("REVIEW".equals(o.getState())) {
        review = review.add(o.getAmount());
        reviewCount++;
      }
      if (!"PAID".equals(o.getState()) || o.getProcessedAt() == null) continue;
      var paid = LocalDate.ofInstant(o.getProcessedAt(), clock.getZone());
      total = total.add(o.getAmount());
      if (paid.getYear() != date.getYear()) continue;
      year = year.add(o.getAmount());
      if (paid.getMonth() != date.getMonth()) continue;
      month = month.add(o.getAmount());
      if (paid.equals(date)) today = today.add(o.getAmount());
    }
    return new Report(members, counts, all, coupons.findAll(), ads, today, month, year, total, review,
        reviewCount, revenue(all, date));
  }

  private PeriodChart revenue(List<ServiceOrder> orders, LocalDate date) {
    var endingMonth = YearMonth.from(date);
    var startingMonth = endingMonth.minusMonths(5);
    var subscriptions = new HashMap<YearMonth, BigDecimal>();
    var advertising = new HashMap<YearMonth, BigDecimal>();
    for (var order : orders) {
      if (!"PAID".equals(order.getState()) || order.getProcessedAt() == null) continue;
      var paid = LocalDate.ofInstant(order.getProcessedAt(), clock.getZone());
      if (paid.isBefore(startingMonth.atDay(1)) || paid.isAfter(date)) continue;
      var fees = order.getRoomId() == null ? subscriptions : advertising;
      fees.merge(YearMonth.from(paid), order.getAmount(), BigDecimal::add);
    }
    var points = new ArrayList<PeriodChart.Point>();
    var shortMonth = DateTimeFormatter.ofPattern("MM/yy");
    var fullMonth = DateTimeFormatter.ofPattern("MM/yyyy");
    for (var period = startingMonth; !period.isAfter(endingMonth); period = period.plusMonths(1)) {
      var through = period.equals(endingMonth) ? date : period.atEndOfMonth();
      points.add(new PeriodChart.Point(shortMonth.format(period), fullMonth.format(period), period.atDay(1), through,
          subscriptions.getOrDefault(period, BigDecimal.ZERO), advertising.getOrDefault(period, BigDecimal.ZERO)));
    }
    return new PeriodChart(List.copyOf(points), true);
  }
}
