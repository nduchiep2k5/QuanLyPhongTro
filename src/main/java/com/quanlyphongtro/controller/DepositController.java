package com.quanlyphongtro.controller;

import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.enums.Role;
import org.springframework.http.*;
import com.quanlyphongtro.service.*;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
public class DepositController {
  private final AuthService auth;
  private final DepositService deposits;
  private final DepositQueryService queries;
  private final VnPayPaymentService payments;

  @GetMapping("/landlord/deposits")
  String landlord(Authentication a, Model model) {
    return show(a, model, true);
  }

  @GetMapping("/tenant/deposits")
  String tenant(Authentication a, Model model) {
    return show(a, model, false);
  }

  private String show(Authentication a, Model model, boolean owner) {
    model.addAttribute("owner", owner);
    model.addAttribute("overview", queries.overview(auth.current(a).getId(), owner));
    model.addAttribute("vnpayEnabled", payments.rentEnabled());
    return "rental/deposits";
  }

  @PostMapping("/tenant/deposits/{id}/vnpay")
  String checkout(@PathVariable Long id, Authentication a, HttpServletRequest request) {
    return "redirect:" + payments.startDeposit(id, auth.current(a).getId(), request.getRemoteAddr());
  }

  @PostMapping("/tenant/deposits/{id}/cancel")
  String cancel(@PathVariable Long id, Authentication a, RedirectAttributes flash) {
    deposits.cancel(id, auth.current(a).getId());
    flash.addFlashAttribute("success", "Đã hủy giữ phòng.");
    return "redirect:/tenant/deposits";
  }

  @PostMapping("/landlord/deposits/{id}/cash")
  String cash(@PathVariable Long id, Authentication a, RedirectAttributes flash) {
    deposits.cash(id, auth.current(a).getId());
    flash.addFlashAttribute("success", "Đã ghi nhận thu cọc trực tiếp.");
    return "redirect:/landlord/deposits";
  }

  @PostMapping("/landlord/deposits/{id}/settle")
  String settle(@PathVariable Long id, @RequestParam long version, @RequestParam String action,
      @RequestParam String amount, @RequestParam String reason, @RequestParam(defaultValue = "false") boolean confirmed,
      Authentication a, RedirectAttributes flash) {
    if (!confirmed || !amount.matches("[0-9]{1,16}([.][0-9]{1,2})?"))
      throw new BusinessException("Nhập số tiền hợp lệ và xác nhận đã thực hiện giao dịch.");
    deposits.settle(id, auth.current(a).getId(), version, action, new BigDecimal(amount), reason);
    flash.addFlashAttribute("success", "Đã ghi nhận giao dịch tiền cọc.");
    return "redirect:/landlord/deposits";
  }

  @PostMapping("/landlord/deposits/{id}/top-up")
  String topUp(@PathVariable Long id, @RequestParam long version, @RequestParam BigDecimal amount,
      @RequestParam String reason, Authentication a, RedirectAttributes flash) {
    deposits.confirmTopUp(id, auth.current(a).getId(), version, amount, reason);
    flash.addFlashAttribute("success", "Đã ghi nhận cọc gia hạn thu bổ sung.");
    return "redirect:/landlord/deposits";
  }

  @PostMapping("/landlord/deposits/{id}/refunds")
  String openRefund(@PathVariable Long id, @RequestParam BigDecimal amount, Authentication a) {
    return "redirect:/landlord/deposits/refunds/" + deposits.openRefund(id, auth.current(a).getId(), amount);
  }

  @GetMapping("/landlord/deposits/refunds/{id}")
  String landlordRefund(@PathVariable Long id, Authentication a, Model model) {
    return showRefund(id, a, model, Role.LANDLORD);
  }

  @GetMapping("/tenant/deposits/refunds/{id}")
  String tenantRefund(@PathVariable Long id, Authentication a, Model model) {
    return showRefund(id, a, model, Role.TENANT);
  }

  private String showRefund(Long id, Authentication a, Model model, Role role) {
    model.addAttribute("owner", role == Role.LANDLORD);
    model.addAttribute("refund", deposits.refund(id, auth.current(a).getId(), role));
    return "rental/refund";
  }

  @GetMapping("/landlord/deposits/refunds/{id}/qr.png")
  ResponseEntity<byte[]> refundQr(@PathVariable Long id, Authentication a) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG)
        .body(deposits.refundQr(id, auth.current(a).getId()));
  }

  @PostMapping("/landlord/deposits/refunds/{id}/{step:report|cancel}")
  String landlordRefundStep(@PathVariable Long id, @PathVariable String step,
      @RequestParam String value, Authentication a, RedirectAttributes flash) {
    deposits.completeRefundStep(id, auth.current(a).getId(), Role.LANDLORD, step, value);
    flash.addFlashAttribute("success", "Đã cập nhật phiếu hoàn cọc.");
    return "redirect:/landlord/deposits/refunds/" + id;
  }

  @PostMapping("/tenant/deposits/refunds/{id}/{step:receive|dispute}")
  String tenantRefundStep(@PathVariable Long id, @PathVariable String step,
      @RequestParam(required = false) String value, Authentication a, RedirectAttributes flash) {
    deposits.completeRefundStep(id, auth.current(a).getId(), Role.TENANT, step, value);
    flash.addFlashAttribute("success", "Đã cập nhật phiếu hoàn cọc.");
    return "redirect:/tenant/deposits/refunds/" + id;
  }
}
