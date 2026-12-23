package com.quanlyphongtro.controller;

import com.quanlyphongtro.repository.*;
import com.quanlyphongtro.service.*;
import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {
  private final AuthService auth;
  private final AdminService admin;
  private final ListingService listings;
  private final TenantService tenants;
  private final CategoryRepository categories;
  private final AmenityRepository amenities;
  private final Clock clock;

  @GetMapping
  String dashboard(
      Authentication a,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      Model m) {
    Long actor = auth.current(a).getId();
    m.addAttribute("stats", admin.stats(actor, from, to));
    m.addAttribute("listingQueue", admin.listingQueue(actor));
    m.addAttribute("rentalActivity", admin.rentalActivity(actor, from, to));
    return "admin/dashboard";
  }

  @GetMapping("/report.csv")
  ResponseEntity<byte[]> csv(
      Authentication a,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to) {
    var map = admin.stats(auth.current(a).getId(), from, to);
    var csv = new CsvDownload("Chỉ tiêu", "Số lượng");
    map.forEach(csv::add);
    return csv.attachment("tong-hop-hoat-dong_" + CsvDownload.range(from, to));
  }

  @GetMapping("/rental-activity.csv")
  ResponseEntity<byte[]> rentalCsv(Authentication a,
      @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
    var points = admin.rentalActivity(auth.current(a).getId(), from, to).points();
    var csv = new CsvDownload("Từ ngày", "Đến ngày", "Yêu cầu thuê mới", "Bắt đầu thuê thực tế");
    for (var point : points) csv.add(point.from(), point.to(), point.first(), point.second());
    String range = points.isEmpty() ? CsvDownload.range(from, to)
        : CsvDownload.range(points.getFirst().from(), points.getLast().to());
    return csv.attachment("hoat-dong-thue-theo-tuan_" + range);
  }

  @GetMapping("/listings/waiting.csv")
  ResponseEntity<byte[]> waitingListingsCsv(Authentication a, @RequestParam(required = false) ReviewAge waitAge) {
    var csv = new CsvDownload("ID bài đăng", "Mã phòng", "Tiêu đề", "Vào hàng chờ (giờ Việt Nam)",
        "Số giờ chờ", "Nhóm thời gian chờ");
    for (var row : admin.waitingListings(auth.current(a).getId(), waitAge)) {
      csv.add(row.id(), row.roomCode(), row.title(), row.since(), row.hours(), row.age().label());
    }
    var group = waitAge == null ? "" : "_" + waitAge.fileTag();
    return csv.attachment("bai-dang-cho-duyet" + group + "_" + LocalDate.now(clock));
  }

  @GetMapping("/users")
  String users(Authentication a, Model m) {
    m.addAttribute("users", admin.users(auth.current(a).getId()));
    return "admin/users";
  }

  @PostMapping("/users/{id}/status")
  String status(
      @PathVariable Long id, @RequestParam boolean ban, Authentication a, RedirectAttributes ra) {
    admin.accountStatus(id, auth.current(a).getId(), ban);
    ra.addFlashAttribute("success", "Đã cập nhật tài khoản.");
    return "redirect:/admin/users";
  }

  @GetMapping("/listings")
  String listings(Authentication a, @RequestParam(required = false) ReviewAge waitAge, Model m) {
    Long actor = auth.current(a).getId();
    var rooms = admin.listings(actor, waitAge);
    m.addAttribute("rooms", rooms);
    m.addAttribute("waitingCount", waitAge == null
        ? rooms.stream().filter(room -> "PENDING_REVIEW".equals(room.listingStatus())).count()
        : rooms.size());
    m.addAttribute("waitAge", waitAge);
    m.addAttribute("audit", admin.audit(auth.current(a).getId()));
    return "admin/listings";
  }

  @PostMapping("/listings/{id}/moderate")
  String moderate(
      @PathVariable Long id,
      @RequestParam String action,
      @RequestParam(defaultValue = "") String reason,
      @RequestParam long version,
      @RequestParam(required = false) ReviewAge waitAge,
      Authentication a,
      RedirectAttributes ra) {
    listings.moderate(id, auth.current(a).getId(), action, reason, version);
    ra.addFlashAttribute("success", "Đã ghi nhận quyết định kiểm duyệt.");
    if (waitAge != null) ra.addAttribute("waitAge", waitAge);
    return "redirect:/admin/listings";
  }

  @GetMapping("/reviews")
  String reviews(Authentication a, Model m) {
    m.addAttribute("reviews", admin.reviews(auth.current(a).getId()));
    return "admin/reviews";
  }

  @PostMapping("/reviews/{id}/moderate")
  String review(
      @PathVariable Long id,
      @RequestParam boolean hide,
      @RequestParam String reason,
      Authentication a,
      RedirectAttributes ra) {
    tenants.moderateReview(id, auth.current(a).getId(), hide, reason);
    ra.addFlashAttribute("success", "Đã xử lý nhận xét.");
    return "redirect:/admin/reviews";
  }

  @GetMapping("/catalog")
  String catalog(Model m) {
    return "admin/catalog";
  }

  @PostMapping("/catalog/{type}")
  String catalog(
      @PathVariable String type,
      @RequestParam(required = false) Long id,
      @RequestParam String name,
      @RequestParam(defaultValue = "false") boolean active,
      Authentication a,
      RedirectAttributes ra) {
    if (type.equals("category")) admin.category(id, name, active, auth.current(a).getId());
    else if (type.equals("amenity")) admin.amenity(id, name, active, auth.current(a).getId());
    else throw new com.quanlyphongtro.exception.BusinessException("Danh mục không hợp lệ.");
    ra.addFlashAttribute("success", "Đã lưu danh mục.");
    return "redirect:/admin/catalog";
  }
}
