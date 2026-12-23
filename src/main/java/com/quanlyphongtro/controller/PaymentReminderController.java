package com.quanlyphongtro.controller;

import com.quanlyphongtro.service.AuthService;
import com.quanlyphongtro.service.PaymentReminderService;
import com.quanlyphongtro.service.RentalContractService;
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
  private final RentalContractService contracts;

  @GetMapping("/tenant/notifications")
  String notifications(Authentication authentication, Model model) {
    Long tenantId = auth.current(authentication).getId();
    model.addAttribute("contractAlerts", contracts.alertsForTenant(tenantId));
    model.addAttribute("depositAlerts", deposits.alerts(tenantId));
    model.addAttribute("notifications", reminders.notificationsForTenant(tenantId));
    return "billing/notifications";
  }
}
