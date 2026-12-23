package com.quanlyphongtro.controller;

import com.quanlyphongtro.service.*;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequiredArgsConstructor
public class PlatformController {
  private final AuthService auth;
  private final PlanService plans;
  private final PlatformDashboard dashboard;
  private final PlatformPaymentService orders;
  private final VnPayPaymentService vnpay;
  private final PayoutService payouts;
  private final RoomQueryService rooms;
  private final Clock clock;

  @GetMapping("/landlord/services")
  String owner(Authentication a, Model m) {
    Long id = auth.current(a).getId();
    m.addAttribute("member", dashboard.member(id));
    m.addAttribute("monthly", dashboard.monthly(id));
    m.addAttribute("ads", dashboard.advertising(id));
    m.addAttribute("orders", dashboard.history(id));
    m.addAttribute("rooms", rooms.owned(id).stream().filter(r -> r.publicVisible()).toList());
    m.addAttribute("offers", plans.catalog());
    m.addAttribute("enabled", vnpay.enabled());
    m.addAttribute("now", clock.instant());
    return "payments/services";
  }

  @GetMapping("/admin/services")
  String admin(Authentication a, Model m) {
    Long id = auth.current(a).getId();
    var report = dashboard.admin(id);
    m.addAttribute("report", report);
    m.addAttribute("orders", report.orders());
    m.addAttribute("banks", payouts.pending(id));
    m.addAttribute("offers", plans.catalog());
    m.addAttribute("now", clock.instant());
    return "payments/admin";
  }

  @PostMapping("/landlord/services/buy")
  String buy(Authentication a, @RequestParam String product, @RequestParam(required=false) Long roomId,
      @RequestParam(defaultValue="") String coupon, HttpServletRequest request) {
    return "redirect:" + vnpay.startService(auth.current(a).getId(), product, roomId, coupon, request.getRemoteAddr());
  }

  @PostMapping("/admin/services/offer")
  String offer(Authentication a, @RequestParam String code, @RequestParam String title,
      @RequestParam BigDecimal price, @RequestParam int days, @RequestParam int roomLimit,
      @RequestParam(defaultValue="false") boolean enabled) {
    plans.configure(auth.current(a).getId(), new PlanService.Price(code, title, price, days, roomLimit, enabled));
    return "redirect:/admin/services";
  }

  @PostMapping("/admin/services/coupon")
  String coupon(Authentication a, @RequestParam String code, @RequestParam int percent,
      @RequestParam LocalDate until, @RequestParam(defaultValue="false") boolean enabled) {
    plans.coupon(auth.current(a).getId(), code, percent, until, enabled);
    return "redirect:/admin/services";
  }

  @PostMapping("/admin/services/orders/{id}/refund")
  String refunded(Authentication a, @PathVariable Long id, @RequestParam String receipt) {
    orders.refunded(auth.current(a).getId(), id, receipt);
    return "redirect:/admin/services";
  }
}
