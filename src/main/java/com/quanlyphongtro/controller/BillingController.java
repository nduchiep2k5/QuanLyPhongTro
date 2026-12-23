package com.quanlyphongtro.controller;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.service.AuthService;
import com.quanlyphongtro.service.BillingService;
import com.quanlyphongtro.service.VnPayPaymentService;
import com.quanlyphongtro.service.RentalService;
import jakarta.validation.Valid;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
public class BillingController {
  private final AuthService auth;
  private final BillingService billing;
  private final VnPayPaymentService vnpay;

  @GetMapping("/landlord/billing")
  String landlordBilling(
      @RequestParam(required = false) Long roomId,
      @RequestParam(required = false) String period,
      @RequestParam(required = false) String status,
      Authentication authentication,
      Model model) {
    Long actor = auth.current(authentication).getId();
    model.addAttribute("activeTenancies", billing.activeTenancies(actor));
    model.addAttribute("closingTenancies", billing.closingTenancies(actor));
    model.addAttribute("statements", billing.ownerStatements(actor, roomId, period, status));
    model.addAttribute("billingRooms", billing.billingRooms(actor));
    model.addAttribute("roomIdFilter", roomId);
    model.addAttribute("periodFilter", period);
    model.addAttribute("statusFilter", status);
    model.addAttribute("defaultPeriod", YearMonth.from(RentalService.today()).toString());
    return "billing/landlord";
  }

  @GetMapping("/tenant/billing")
  String tenantBilling(Authentication authentication, Model model) {
    model.addAttribute("statements", billing.tenantStatements(auth.current(authentication).getId()));
    return "billing/tenant";
  }

  @GetMapping("/landlord/billing/{id}")
  String landlordStatement(@PathVariable Long id, Authentication authentication, Model model) {
    return show(id, authentication, Role.LANDLORD, model);
  }

  @GetMapping("/tenant/billing/{id}")
  String tenantStatement(@PathVariable Long id, Authentication authentication, Model model) {
    return show(id, authentication, Role.TENANT, model);
  }

  @GetMapping("/landlord/billing/reading-suggestion")
  @ResponseBody
  org.springframework.http.ResponseEntity<BillingService.ReadingSuggestion> readingSuggestion(
      @RequestParam Long tenancyId, @RequestParam String period,
      @RequestParam(required = false) Boolean advanceBilling, Authentication authentication) {
    return org.springframework.http.ResponseEntity.ok()
        .cacheControl(org.springframework.http.CacheControl.noStore())
        .body(billing.readingSuggestion(tenancyId, auth.current(authentication).getId(), period, advanceBilling));
  }

  @PostMapping("/landlord/billing/drafts")
  String createDraft(
      @RequestParam Long tenancyId,
      Authentication authentication,
      @Valid @ModelAttribute("billingForm") Forms.BillingDraft form,
      BindingResult binding,
      RedirectAttributes redirect) {
    validate(binding);
    Long id = billing.createDraft(tenancyId, auth.current(authentication).getId(), form);
    redirect.addFlashAttribute("success", "Đã tạo bản nháp bảng kê. Hãy kiểm tra rồi phát hành.");
    return "redirect:/landlord/billing/" + id;
  }

  @PostMapping("/landlord/billing/closing-drafts")
  String createClosingDraft(@RequestParam Long tenancyId, Authentication authentication,
      @Valid @ModelAttribute("billingForm") Forms.BillingDraft form, BindingResult binding,
      RedirectAttributes redirect) {
    validate(binding);
    Long id = billing.createClosingDraft(tenancyId, auth.current(authentication).getId(), form);
    redirect.addFlashAttribute("success", "Đã tạo bản nháp điện nước khi trả phòng.");
    return "redirect:/landlord/billing/" + id;
  }

  @PostMapping("/landlord/billing/{id}/draft")
  String updateDraft(
      @PathVariable Long id,
      Authentication authentication,
      @Valid @ModelAttribute("billingForm") Forms.BillingDraft form,
      BindingResult binding,
      RedirectAttributes redirect) {
    validate(binding);
    billing.updateDraft(id, auth.current(authentication).getId(), form);
    redirect.addFlashAttribute("success", "Đã cập nhật chỉ số trong bản nháp.");
    return "redirect:/landlord/billing/" + id;
  }

  @PostMapping("/landlord/billing/{id}/issue")
  String issue(@PathVariable Long id, Authentication authentication, RedirectAttributes redirect) {
    billing.issue(id, auth.current(authentication).getId());
    redirect.addFlashAttribute("success", "Đã phát hành bảng kê và chốt các đơn giá, khoản tiền.");
    return "redirect:/landlord/billing/" + id;
  }

  @PostMapping("/landlord/billing/{id}/cash-payment")
  String confirmCash(
      @PathVariable Long id,
      Authentication authentication,
      @Valid @ModelAttribute("receiptForm") Forms.CashReceipt form,
      BindingResult binding,
      RedirectAttributes redirect) {
    validate(binding);
    billing.confirmCashPayment(id, auth.current(authentication).getId(), form.getPaidAt(), form.getAmount());
    redirect.addFlashAttribute("success", "Đã lưu xác nhận thu tiền mặt và người xác nhận.");
    return "redirect:/landlord/billing/" + id;
  }

  private String show(Long id, Authentication authentication, Role role, Model model) {
    var statement = billing.view(id, auth.current(authentication).getId(), role);
    model.addAttribute("statement", statement);
    model.addAttribute("billingForm", draftForm(statement));
    model.addAttribute("receiptForm", receiptForm(statement));
    model.addAttribute("ownerRoute", role == Role.LANDLORD);
    model.addAttribute("vnpayEnabled", vnpay.rentEnabled());
    var paymentAttempts =
        vnpay.attemptsForStatement(id, auth.current(authentication).getId(), role);
    model.addAttribute("paymentAttempts", paymentAttempts);
    model.addAttribute(
        "pendingPayment",
        paymentAttempts.stream().filter(VnPayPaymentService.PaymentAttemptView::active).findFirst().orElse(null));
    return "billing/detail";
  }

  private Forms.BillingDraft draftForm(BillingService.StatementView statement) {
    var form = new Forms.BillingDraft();
    form.setPeriod(statement.period());
    form.setAdvanceBilling(statement.advanceBilling());
    form.setRequestedDueDate(statement.requestedDueDate());
    form.setElectricityStart(statement.electricityStart());
    form.setElectricityEnd(statement.electricityEnd());
    form.setWaterStart(statement.waterStart());
    form.setWaterEnd(statement.waterEnd());
    form.setWaterPersonCount(statement.waterPersonCount());
    return form;
  }

  private Forms.CashReceipt receiptForm(BillingService.StatementView statement) {
    var form = new Forms.CashReceipt();
    form.setPaidAt(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).truncatedTo(ChronoUnit.SECONDS));
    form.setAmount(statement.totalAmount());
    return form;
  }

  private void validate(BindingResult binding) {
    if (binding.hasErrors()) throw new BusinessException("Vui lòng kiểm tra lại các trường đã nhập.");
  }
}
