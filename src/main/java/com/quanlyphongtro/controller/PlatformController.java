package com.quanlyphongtro.controller;

import com.quanlyphongtro.config.Labels;
import com.quanlyphongtro.service.*;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.*;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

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
  private final Labels labels;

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
  String admin(Authentication a, @RequestParam(required = false) ReviewAge bankAge,
      @ModelAttribute("orderFilter") ServiceOrderFilter filter, Model m) {
    Long id = auth.current(a).getId();
    var report = dashboard.admin(id);
    var now = clock.instant();
    var pending = pendingBanks(id);
    m.addAttribute("report", report);
    m.addAttribute("orders", filter.apply(report.orders(), clock.getZone()));
    m.addAttribute("bankQueue", ReviewAge.summarize(pending.stream().map(row -> row.bank().getCreatedAt()), now));
    m.addAttribute("banks", bankGroup(pending, bankAge, now));
    m.addAttribute("bankAge", bankAge);
    m.addAttribute("offers", plans.catalog());
    m.addAttribute("now", now);
    return "payments/admin";
  }

  @GetMapping("/admin/services/revenue.csv")
  ResponseEntity<byte[]> revenueCsv(Authentication a) {
    var points = dashboard.adminRevenue(auth.current(a).getId()).points();
    var csv = new CsvDownload("Tháng", "Gói quản lý (VND)", "Quảng bá (VND)", "Tổng phí đã thu (VND)", "Môi trường");
    for (var point : points) {
      csv.add(YearMonth.from(point.from()), point.first(), point.second(), point.first().add(point.second()), "Sandbox");
    }
    return csv.attachment("phi-dich-vu-theo-thang_sandbox_"
        + CsvDownload.range(points.getFirst().from(), points.getLast().to()));
  }

  @GetMapping("/admin/services/orders.csv")
  ResponseEntity<byte[]> ordersCsv(Authentication a, @ModelAttribute ServiceOrderFilter filter) {
    var now = clock.instant();
    var zone = clock.getZone();
    var selected = filter.apply(dashboard.adminOrders(auth.current(a).getId()), zone);
    var csv = new CsvDownload("Mã đơn", "ID chủ trọ", "Nhóm dịch vụ", "Tên dịch vụ", "ID phòng",
        "Giá niêm yết (VND)", "Mã giảm giá", "Số tiền đơn (VND)", "Trạng thái",
        "Thời điểm tạo (giờ Việt Nam)", "Thời điểm xử lý (giờ Việt Nam)", "Mã giao dịch VNPAY", "Môi trường");
    for (var order : selected) {
      csv.add(order.getReference(), order.getOwnerId(), order.getRoomId() == null ? "Gói quản lý" : "Quảng bá",
          order.getTitle(), order.getRoomId(), order.getListPrice(), order.getCoupon(), order.getAmount(),
          labels.serviceState(order.stateAt(now)), order.getCreatedAt(), order.getProcessedAt(),
          order.getTransactionNo(), "Sandbox");
    }
    var from = filter.orderFrom() != null ? filter.orderFrom() : selected.stream()
        .map(o -> LocalDate.ofInstant(o.getCreatedAt(), zone)).min(LocalDate::compareTo).orElse(null);
    var to = filter.orderTo() != null ? filter.orderTo() : selected.stream()
        .map(o -> LocalDate.ofInstant(o.getCreatedAt(), zone)).max(LocalDate::compareTo)
        .orElse(LocalDate.ofInstant(now, zone));
    return csv.attachment("giao-dich-dich-vu_sandbox" + filter.fileSuffix() + "_" + CsvDownload.range(from, to));
  }

  @GetMapping("/admin/services/banks/waiting.csv")
  ResponseEntity<byte[]> waitingBanksCsv(Authentication a, @RequestParam(required = false) ReviewAge bankAge) {
    var now = clock.instant();
    var csv = new CsvDownload("ID hồ sơ", "Ngân hàng", "Số tài khoản đã che",
        "Vào hàng chờ (giờ Việt Nam)", "Số giờ chờ", "Nhóm thời gian chờ");
    for (var row : bankGroup(pendingBanks(auth.current(a).getId()), bankAge, now)) {
      var bank = row.bank();
      var number = bank.getAccountNumber();
      var since = bank.getCreatedAt();
      csv.add(bank.getId(), bank.getBank(), "****" + number.substring(Math.max(0, number.length() - 4)),
          since, ReviewAge.hours(since, now), ReviewAge.at(since, now).label());
    }
    var group = bankAge == null ? "" : "_" + bankAge.fileTag();
    return csv.attachment("ngan-hang-cho-xac-minh" + group + "_" + LocalDate.ofInstant(now, clock.getZone()));
  }

  private List<PayoutService.Review> pendingBanks(Long admin) {
    return payouts.pending(admin).stream()
        .sorted(Comparator.comparing(row -> row.bank().getCreatedAt())).toList();
  }

  private List<PayoutService.Review> bankGroup(List<PayoutService.Review> pending, ReviewAge age, Instant now) {
    return age == null ? pending : pending.stream()
        .filter(row -> ReviewAge.at(row.bank().getCreatedAt(), now) == age).toList();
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
  String refunded(Authentication a, @PathVariable Long id, @RequestParam String receipt,
      @RequestParam(required = false) ReviewAge bankAge, @ModelAttribute ServiceOrderFilter filter,
      RedirectAttributes redirect) {
    orders.refunded(auth.current(a).getId(), id, receipt);
    if (bankAge != null) redirect.addAttribute("bankAge", bankAge);
    filter.retain(redirect);
    return "redirect:/admin/services#service-orders";
  }
}
