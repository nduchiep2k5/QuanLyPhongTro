package com.quanlyphongtro.controller;

import com.quanlyphongtro.service.AuthService;
import com.quanlyphongtro.service.VnPayPaymentService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequiredArgsConstructor
public class VnPayController {
  private final AuthService auth;
  private final VnPayPaymentService payments;

  @PostMapping("/tenant/billing/{id}/vnpay")
  String startPayment(
      @PathVariable Long id,
      Authentication authentication,
      HttpServletRequest request) {
    String paymentUrl = payments.startPayment(
        id, auth.current(authentication).getId(), request.getRemoteAddr());
    return "redirect:" + paymentUrl;
  }

  @GetMapping("/tenant/billing/vnpay-return")
  String returnFromVnPay(
      @RequestParam MultiValueMap<String, String> parameters,
      Authentication authentication,
      Model model) {
    model.addAttribute(
        "result", payments.returnResult(parameters, auth.current(authentication).getId()));
    return "billing/vnpay-return";
  }

  @GetMapping("/vnpay/ipn")
  @ResponseBody
  ResponseEntity<Map<String, String>> ipn(@RequestParam MultiValueMap<String, String> parameters) {
    var response = payments.handleIpn(parameters);
    return ResponseEntity.ok(Map.of("RspCode", response.code(), "Message", response.message()));
  }
}
