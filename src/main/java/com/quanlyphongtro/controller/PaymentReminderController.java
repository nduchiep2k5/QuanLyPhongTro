package com.quanlyphongtro.controller;

import com.quanlyphongtro.service.AuthService;
import com.quanlyphongtro.service.PaymentReminderService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class PaymentReminderController {
  private final AuthService auth;
  private final com.quanlyphongtro.service.DepositQueryService deposits;
  private final PaymentReminderService reminders;

  @GetMapping("/tenant/notifications")
  String notifications(Authentication authentication, Model model) {
    model.addAttribute("depositAlerts", deposits.alerts(auth.current(authentication).getId()));
    model.addAttribute("notifications", reminders.notificationsForTenant(auth.current(authentication).getId()));
    return "billing/notifications";
  }
}
