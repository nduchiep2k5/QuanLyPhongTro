package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@RequiredArgsConstructor
public class PlanService {
  private final OwnerPlanRepository plans;
  private final ServiceOfferRepository offers;
  private final ServiceCouponRepository coupons;
  private final RoomRepository rooms;
  private final AccountRepository accounts;
  private final AccessService access;
  private final Clock clock;

  public record Price(String code, String title, BigDecimal price, int days, int roomLimit,
      boolean enabled) {}

  private static Price price(String code, String name, long value, int days, int rooms) {
    return new Price(code, name, BigDecimal.valueOf(value), days, rooms, true);
  }

  private static final List<Price> DEFAULTS = List.of(
      price("FREE", "Miễn phí", 0, 0, 3),
      price("BASIC", "Cơ bản", 49000, 30, 15),
      price("PRO", "Chuyên nghiệp", 99000, 30, 50),
      price("BUSINESS", "Doanh nghiệp", 199000, 30, 150),
      price("FEATURED", "Tin nổi bật", 20000, 7, 0),
      price("VIP", "Tin VIP", 50000, 7, 0),
      price("PREMIUM", "VIP đặc biệt", 100000, 7, 0),
      price("BUMP", "Đẩy tin một lần", 5000, 0, 0));

  public List<Price> catalog() {
    var saved = offers.findAll();
    return DEFAULTS.stream().map(base -> saved.stream().filter(o -> o.getCode().equals(base.code()))
        .map(o -> new Price(o.getCode(), o.getTitle(), o.getPrice(), o.getDays(), o.getRoomLimit(),
            o.isEnabled())).findFirst().orElse(base)).toList();
  }

  public Price offer(String code) {
    return catalog().stream().filter(p -> p.code().equals(code)).findFirst()
        .orElseThrow(AccessService::missing);
  }

  public void configure(Long admin, Price p) {
    access.role(admin, Role.ADMIN);
    var previous = offer(p.code());
    boolean free = p.code().equals("FREE");
    if (p.title().isBlank() || p.title().length() > 100 || p.price().stripTrailingZeros().scale() > 0
        || p.price().compareTo(BigDecimal.valueOf(999999999)) > 0
        || (free ? p.price().signum() != 0 || !p.enabled() : p.price().signum() <= 0)
        || p.days() < (previous.days() == 0 ? 0 : 1) || p.days() > (previous.days() == 0 ? 0 : 366)
        || p.roomLimit() < (previous.roomLimit() == 0 ? 0 : 1)
        || p.roomLimit() > (previous.roomLimit() == 0 ? 0 : 100000))
      throw new BusinessException("Kiểm tra tên, giá nguyên đồng, số ngày và hạn mức của gói.");
    if (p.roomLimit() > 0) {
      int prior = 0;
      for (var offer : catalog()) {
        if (offer.roomLimit() == 0) continue;
        int limit = p.code().equals(offer.code()) ? p.roomLimit() : offer.roomLimit();
        if (limit <= prior)
          throw new BusinessException("Hạn mức cần tăng dần từ Miễn phí đến Doanh nghiệp.");
        prior = limit;
      }
    }
    var o = offers.findByCode(p.code()).orElseGet(ServiceOffer::new);
    o.setCode(p.code());
    o.setTitle(p.title().strip());
    o.setDays(p.days());
    o.setRoomLimit(p.roomLimit());
    o.setEnabled(p.enabled());
    o.setPrice(p.price());
    offers.save(o);
  }

  public void coupon(Long admin, String code, int percent, LocalDate until, boolean enabled) {
    access.role(admin, Role.ADMIN);
    code = code.strip().toUpperCase(Locale.ROOT);
    if (!code.matches("[A-Z0-9]{3,24}") || percent < 1 || percent > 99
        || (enabled && until.isBefore(LocalDate.now(clock))))
      throw new BusinessException("Mã cần 3–24 chữ hoặc số, giảm 1–99% và còn hạn khi bật.");
    var coupon = coupons.findByCode(code).orElseGet(ServiceCoupon::new);
    coupon.setCode(code);
    coupon.setPercentOff(percent);
    coupon.setValidUntil(until);
    coupon.setEnabled(enabled);
    coupons.save(coupon);
  }

  public Optional<OwnerPlan> active(Long id) {
    return plans.findByOwnerId(id).filter(p -> p.getExpiresAt().isAfter(clock.instant()));
  }

  public boolean autoMatch(Long id) {
    return active(id).map(p -> Set.of("PRO", "BUSINESS").contains(p.getProduct())).orElse(false);
  }

  public int limit(Long id) {
    return active(id).map(OwnerPlan::getRoomLimit).orElseGet(() -> offer("FREE").roomLimit());
  }

  public long usage(Long id) {
    return rooms.countByLandlordIdAndStatusNot(id, RoomStatus.ARCHIVED);
  }

  void checkCapacity(Long id) {
    accounts.lock(id).orElseThrow(AccessService::missing);
    access.role(id, Role.LANDLORD);
    if (usage(id) >= limit(id))
      throw new BusinessException("Đã hết hạn mức phòng. Vào Dịch vụ để nâng cấp hoặc gia hạn.");
  }
}
