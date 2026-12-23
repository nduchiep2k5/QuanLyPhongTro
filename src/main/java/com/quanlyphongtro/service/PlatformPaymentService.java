package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import com.quanlyphongtro.service.VnPayPaymentService.IpnResponse;
import java.math.*;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@RequiredArgsConstructor
public class PlatformPaymentService {
  private final AccountRepository accounts;
  private final RoomRepository rooms;
  private final ListingRepository listings;
  private final ServiceOrderRepository orders;
  private final ServiceCouponRepository coupons;
  private final OwnerPlanRepository plans;
  private final ListingPromotionRepository promotions;
  private final AccessService access;
  private final PlanService catalog;
  private final Clock clock;

  ServiceOrder begin(Long owner, String product, Long roomId, String discount) {
    accounts.lock(owner).orElseThrow(AccessService::missing);
    access.role(owner, Role.LANDLORD);
    var p = catalog.offer(product);
    if (!p.enabled() || p.price().signum() <= 0)
      throw new BusinessException("Dịch vụ chưa mở bán.");
    if (p.roomLimit() > 0) {
      var current = catalog.active(owner);
      if (current.isPresent() && !current.get().getProduct().equals(product)
          && current.get().getRoomLimit() >= p.roomLimit())
        throw new BusinessException("Chỉ được gia hạn hoặc nâng cấp khi gói còn hiệu lực.");
      if (roomId != null) throw AccessService.forbidden();
    } else {
      if (roomId == null) throw new BusinessException("Vui lòng chọn tin đăng.");
      var room = rooms.lock(roomId).orElseThrow(AccessService::missing);
      access.owner(room, owner);
      if (!listings.findByRoomId(roomId).map(AccessService::publicRoom).orElse(false))
        throw new BusinessException("Chỉ quảng bá phòng trống có tin đang công khai.");
    }
    Instant now = clock.instant();
    if (orders.existsByOwnerIdAndStateAndExpiresAtAfter(owner, "PENDING", now))
      throw new BusinessException("Có giao dịch dịch vụ đang chờ IPN. Vui lòng kiểm tra lịch sử.");
    var order = new ServiceOrder();
    order.setOwnerId(owner);
    order.setRoomId(roomId);
    order.setTitle(p.title());
    order.setProduct(product);
    order.setRoomLimit(p.roomLimit());
    order.setDays(p.days());
    order.setListPrice(p.price());
    order.setAmount(p.price());
    if (discount != null && !discount.isBlank()) {
      var coupon = coupons.findByCode(discount.strip().toUpperCase(Locale.ROOT))
          .filter(c -> c.isEnabled() && !c.getValidUntil().isBefore(LocalDate.now(clock)))
          .orElseThrow(() -> new BusinessException("Mã giảm giá không hợp lệ hoặc hết hạn."));
      order.setCoupon(coupon.getCode());
      order.setAmount(p.price().multiply(BigDecimal.valueOf(100 - coupon.getPercentOff()))
          .movePointLeft(2).setScale(0, RoundingMode.HALF_UP).max(BigDecimal.ONE));
    }
    order.setReference("DV" + UUID.randomUUID().toString().replace("-", "").substring(0, 30));
    order.setState("PENDING");
    order.setExpiresAt(now.plusSeconds(900));
    return orders.save(order);
  }

  IpnResponse ipn(String reference, Map<String,String> data) {
    var id = orders.ownerFor(reference).orElse(null);
    if (id == null) return new IpnResponse("01", "Order not found");
    var owner = accounts.lock(id).orElseThrow();
    var order = orders.findByReference(reference).orElseThrow();
    if (order.getProcessedAt() != null) return new IpnResponse("02", "Already processed");
    if (!order.getAmount().movePointRight(2).toBigIntegerExact().toString().equals(data.get("vnp_Amount"))
        || !"VND".equals(data.getOrDefault("vnp_CurrCode", "VND")))
      return new IpnResponse("04", "Invalid amount");
    String code = data.getOrDefault("vnp_ResponseCode", "");
    String status = data.getOrDefault("vnp_TransactionStatus", "");
    String number = data.getOrDefault("vnp_TransactionNo", "");
    boolean ok = "00".equals(code) && "00".equals(status);
    if (!code.matches("[0-9]{2}") || !status.matches("[0-9]{2}")
        || !number.matches("[0-9]{1,64}") || (ok && number.matches("0+")))
      return new IpnResponse("99", "Invalid result");
    if (ok && orders.existsByTransactionNo(number)) return new IpnResponse("02", "Duplicate");
    var now = clock.instant();
    order.setProcessedAt(now);
    order.setResultCode(code + "/" + status);
    order.setState("FAILED");
    if (ok) {
      order.setTransactionNo(number);
      boolean applied = now.isBefore(order.getExpiresAt()) && owner.getStatus() == AccountStatus.ACTIVE
          && (order.getRoomId() == null ? subscribe(order, now) : promote(order, now));
      order.setState(applied ? "PAID" : "REVIEW");
    }
    return new IpnResponse("00", "Confirm Success");
  }

  private boolean subscribe(ServiceOrder o, Instant now) {
    var plan = plans.findByOwnerId(o.getOwnerId()).orElseGet(OwnerPlan::new);
    long seconds = Duration.ofDays(o.getDays()).toSeconds();
    if (plan.getExpiresAt() != null && plan.getExpiresAt().isAfter(now)) {
      long remaining = Duration.between(now, plan.getExpiresAt()).toSeconds();
      if (plan.getProduct().equals(o.getProduct())) {
        seconds += remaining;
      } else {
        // Carry unused list-price value into the upgraded term.
        seconds += plan.getTermPrice().multiply(BigDecimal.valueOf(remaining))
            .multiply(BigDecimal.valueOf(o.getDays()))
            .divide(o.getListPrice().multiply(BigDecimal.valueOf(plan.getTermDays())),
                0, RoundingMode.DOWN).longValueExact();
      }
    }
    plan.setOwnerId(o.getOwnerId());
    plan.setRoomLimit(o.getRoomLimit());
    plan.setProduct(o.getProduct());
    plan.setExpiresAt(now.plusSeconds(seconds));
    plan.setReminderDays(0);
    plan.setTermPrice(o.getListPrice());
    plan.setTermDays(o.getDays());
    plans.save(plan);
    return true;
  }

  private boolean promote(ServiceOrder o, Instant now) {
    var room = rooms.lock(o.getRoomId()).orElseThrow();
    if (!room.getLandlord().getId().equals(o.getOwnerId())
        || !listings.findByRoomId(room.getId()).map(AccessService::publicRoom).orElse(false)) return false;
    var ad = promotions.findByRoomId(room.getId()).orElseGet(ListingPromotion::new);
    ad.setRoom(room);
    switch (o.getProduct()) {
      case "BUMP" -> ad.setBumpedAt(now);
      case "FEATURED" -> ad.setFeaturedUntil(extend(ad.getFeaturedUntil(), now, o));
      case "VIP" -> ad.setVipUntil(extend(ad.getVipUntil(), now, o));
      case "PREMIUM" -> ad.setPremiumUntil(extend(ad.getPremiumUntil(), now, o));
      default -> { return false; }
    }
    promotions.save(ad);
    return true;
  }

  private Instant extend(Instant existing, Instant now, ServiceOrder o) {
    return (existing != null && existing.isAfter(now) ? existing : now).plus(Duration.ofDays(o.getDays()));
  }

  public void refunded(Long admin, Long orderId, String receipt) {
    access.role(admin, Role.ADMIN);
    var o = orders.findById(orderId).orElseThrow(AccessService::missing);
    if (!"REVIEW".equals(o.getState()) || receipt.isBlank() || receipt.length() > 150)
      throw new BusinessException("Kiểm tra đơn cần đối soát và mã biên nhận hoàn tiền.");
    o.setResolution("Quản trị #" + admin + " · " + DepositService.time(clock.instant()) + " · " + receipt);
    o.setState("REFUNDED");
  }
}
