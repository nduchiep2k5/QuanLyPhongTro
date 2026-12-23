package com.quanlyphongtro.controller;

import com.quanlyphongtro.exception.BusinessException;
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
}
