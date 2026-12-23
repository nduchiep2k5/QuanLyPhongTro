package com.quanlyphongtro.config;

import java.util.Map;
import org.springframework.stereotype.Component;

@Component("labels")
public class Labels {
  private final Map<String, String> labels =
      Map.ofEntries(
          Map.entry("TENANT", "Người tìm thuê"),
          Map.entry("LANDLORD", "Chủ trọ"),
          Map.entry("ADMIN", "Quản trị viên"),
          Map.entry("ACTIVE", "Đang hoạt động"),
          Map.entry("BANNED", "Đã khóa"),
          Map.entry("AVAILABLE", "Phòng trống"),
          Map.entry("RESERVED", "Đã giữ phòng"),
          Map.entry("OCCUPIED", "Đang có người thuê"),
          Map.entry("MAINTENANCE", "Bảo trì"),
          Map.entry("ARCHIVED", "Đã lưu trữ"),
          Map.entry("DRAFT", "Bản nháp"),
          Map.entry("PENDING_REVIEW", "Chờ kiểm duyệt"),
          Map.entry("APPROVED", "Đã duyệt"),
          Map.entry("REJECTED", "Đã từ chối"),
          Map.entry("BLOCKED", "Bị chặn"),
          Map.entry("PENDING", "Đang chờ"),
          Map.entry("ACCEPTED", "Đã chấp nhận"),
          Map.entry("CANCELLED", "Đã hủy"),
          Map.entry("PENDING_MOVE_IN", "Chờ nhận phòng"),
          Map.entry("COMPLETED", "Đã kết thúc"),
          Map.entry("ISSUED", "Đã phát hành"),
          Map.entry("UNPAID", "Chưa thanh toán"),
          Map.entry("PENDING_APPROVAL", "Chờ chủ trọ duyệt"),
          Map.entry("PENDING_PAYMENT", "Chờ thanh toán cọc"),
          Map.entry("SETTLING", "Chờ quyết toán"),
          Map.entry("PARTIALLY_REFUNDED", "Đã hoàn một phần"),
          Map.entry("REFUNDED", "Đã hoàn số dư"),
          Map.entry("DEDUCTED", "Đã khấu trừ toàn bộ"),
          Map.entry("PAID", "Đã thanh toán"),
          Map.entry("OVERDUE", "Quá hạn"),
          Map.entry("BEFORE_DUE", "Sắp đến hạn"),
          Map.entry("DUE_TODAY", "Đến hạn hôm nay"),
          Map.entry("NOT_CONFIGURED", "Chưa bật SMTP"),
          Map.entry("SENT", "Đã gửi email"),
          Map.entry("FAILED", "Giao dịch thất bại"),
          Map.entry("SUCCEEDED", "Thanh toán thành công"),
          Map.entry("EXPIRED", "Hết hạn chờ thanh toán"),
          Map.entry("DUPLICATE", "Đã có thanh toán trước đó"),
          Map.entry("VNPAY", "VNPAY Sandbox"),
          Map.entry("FREE", "Miễn phí"),
          Map.entry("BASIC", "Cơ bản"),
          Map.entry("PRO", "Chuyên nghiệp"),
          Map.entry("BUSINESS", "Doanh nghiệp"),
          Map.entry("VERIFIED", "Đã xác minh"),
          Map.entry("MATCHED", "Đã khớp"),
          Map.entry("MANUAL", "Chờ kiểm tra thủ công"),
          Map.entry("AMOUNT", "Sai số tiền"),
          Map.entry("REVIEW", "Cần đối soát"),
          Map.entry("VIETQR", "Chuyển khoản VietQR"),
          Map.entry("CASH", "Tiền mặt"),
          Map.entry("VISIBLE", "Đang hiển thị"),
          Map.entry("HIDDEN", "Đã ẩn"),
          Map.entry("DELETED", "Đã xóa"));

  public String time(java.time.Instant instant) {
    return com.quanlyphongtro.service.DepositService.time(instant);
  }

  public String money(java.math.BigDecimal value) {
    return java.text.NumberFormat.getNumberInstance(java.util.Locale.forLanguageTag("vi-VN"))
        .format(value) + " ₫";
  }

  public String serviceState(String state) {
    return switch (state) {
      case "REFUNDED" -> "Đã hoàn phí";
      case "PENDING" -> "Chờ VNPAY";
      case "PAID" -> "Đã kích hoạt";
      default -> get(state);
    };
  }

  public String get(String key) {
    return labels.getOrDefault(key, key);
  }
}
