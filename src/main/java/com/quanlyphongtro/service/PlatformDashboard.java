package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.repository.*;
import java.math.BigDecimal;
import java.time.*;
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
      BigDecimal total, BigDecimal review) {}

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
    for (var o : all) {
      if ("REVIEW".equals(o.getState())) review = review.add(o.getAmount());
      if (!"PAID".equals(o.getState())) continue;
      var paid = LocalDate.ofInstant(o.getProcessedAt(), clock.getZone());
      total = total.add(o.getAmount());
      if (paid.getYear() != date.getYear()) continue;
      year = year.add(o.getAmount());
      if (paid.getMonth() != date.getMonth()) continue;
      month = month.add(o.getAmount());
      if (paid.equals(date)) today = today.add(o.getAmount());
    }
    return new Report(members, counts, all, coupons.findAll(), ads, today, month, year, total, review);
  }
}
