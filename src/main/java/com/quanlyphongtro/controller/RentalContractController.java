package com.quanlyphongtro.controller;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.service.AuthService;
import com.quanlyphongtro.service.RentalContractService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
public class RentalContractController {
  private final AuthService auth;
  private final RentalContractService contracts;

  @GetMapping("/landlord/tenancies/{id}/contract")
  String landlordContract(@PathVariable Long id, Authentication authentication, Model model) {
    return show(id, authentication, Role.LANDLORD, model);
  }

  @GetMapping("/tenant/tenancies/{id}/contract")
  String tenantContract(@PathVariable Long id, Authentication authentication, Model model) {
    return show(id, authentication, Role.TENANT, model);
  }

  @PostMapping("/landlord/tenancies/{id}/contract/draft")
  String createDraft(@PathVariable Long id, @RequestParam(required = false) LocalDate termEndDate,
      Authentication authentication, RedirectAttributes redirect) {
    contracts.createDraft(id, auth.current(authentication).getId(), termEndDate);
    redirect.addFlashAttribute("success", "Đã tạo bản nháp hợp đồng phiên bản 1.");
    return "redirect:/landlord/tenancies/" + id + "/contract";
  }

  @PostMapping("/landlord/tenancies/{id}/contract/revisions")
  String revision(
      @PathVariable Long id,
      Authentication authentication,
      @Valid @ModelAttribute("draftForm") Forms.ContractDraft form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    if (binding.hasErrors()) {
      var page = contracts.view(id, auth.current(authentication).getId(), Role.LANDLORD);
      model.addAttribute("contractPage", page);
      model.addAttribute("signatureForm", signatureForm(page));
      model.addAttribute("ownerRoute", true);
      return "rental/contract";
    }
    contracts.createRevision(id, auth.current(authentication).getId(), form.getContent(), form.getTermEndDate());
    redirect.addFlashAttribute("success", "Đã lưu phiên bản mới. Hai bên cần xác nhận lại phiên bản này.");
    return "redirect:/landlord/tenancies/" + id + "/contract";
  }

  @PostMapping("/landlord/tenancies/{id}/contract/sign")
  String landlordSign(
      @PathVariable Long id,
      Authentication authentication,
      @Valid @ModelAttribute("signatureForm") Forms.ContractSignature form,
      BindingResult binding,
      RedirectAttributes redirect) {
    if (binding.hasErrors()) throw new BusinessException("Nhập mật khẩu hiện tại và xác nhận đã đọc hợp đồng.");
    contracts.sign(id, auth.current(authentication).getId(), Role.LANDLORD, form);
    redirect.addFlashAttribute("success", "Đã lưu xác nhận của chủ trọ cho phiên bản hiện tại.");
    return "redirect:/landlord/tenancies/" + id + "/contract";
  }

  @PostMapping("/tenant/tenancies/{id}/contract/sign")
  String tenantSign(
      @PathVariable Long id,
      Authentication authentication,
      @Valid @ModelAttribute("signatureForm") Forms.ContractSignature form,
      BindingResult binding,
      RedirectAttributes redirect) {
    if (binding.hasErrors()) throw new BusinessException("Nhập mật khẩu hiện tại và xác nhận đã đọc hợp đồng.");
    contracts.sign(id, auth.current(authentication).getId(), Role.TENANT, form);
    redirect.addFlashAttribute("success", "Đã lưu xác nhận của người thuê cho phiên bản hiện tại.");
    return "redirect:/tenant/tenancies/" + id + "/contract";
  }

  @PostMapping("/tenant/tenancies/{id}/contract/renewals")
  String requestRenewal(@PathVariable Long id, @RequestParam LocalDate endsOn,
      Authentication authentication, RedirectAttributes redirect) {
    contracts.requestRenewal(id, auth.current(authentication).getId(), endsOn);
    redirect.addFlashAttribute("success", "Đã gửi yêu cầu gia hạn.");
    return "redirect:/tenant/tenancies/" + id + "/contract";
  }

  @PostMapping("/landlord/tenancies/{id}/contract/renewals/{renewalId}")
  String decideRenewal(@PathVariable Long id, @PathVariable Long renewalId, @RequestParam boolean approve,
      @RequestParam(required = false) BigDecimal monthlyRent,
      @RequestParam(required = false) BigDecimal agreedDeposit, @RequestParam(required = false) String reason,
      Authentication authentication, RedirectAttributes redirect) {
    contracts.decideRenewal(id, auth.current(authentication).getId(), renewalId, approve, monthlyRent, agreedDeposit, reason);
    redirect.addFlashAttribute("success", approve ? "Đã tạo phụ lục để hai bên xác nhận." : "Đã từ chối yêu cầu gia hạn.");
    return "redirect:/landlord/tenancies/" + id + "/contract";
  }

  @PostMapping("/tenant/tenancies/{id}/contract/renewals/{renewalId}/withdraw")
  String withdrawRenewal(@PathVariable Long id, @PathVariable Long renewalId, @RequestParam String reason,
      Authentication authentication, RedirectAttributes redirect) {
    contracts.withdrawRenewal(id, auth.current(authentication).getId(), renewalId, reason);
    redirect.addFlashAttribute("success", "Đã rút yêu cầu gia hạn.");
    return "redirect:/tenant/tenancies/" + id + "/contract";
  }

  @GetMapping({
    "/landlord/tenancies/{id}/contract/versions/{version}/download",
    "/tenant/tenancies/{id}/contract/versions/{version}/download"
  })
  ResponseEntity<byte[]> download(
      @PathVariable Long id,
      @PathVariable int version,
      Authentication authentication,
      jakarta.servlet.http.HttpServletRequest request) {
    Role role = request.getServletPath().startsWith("/landlord/") ? Role.LANDLORD : Role.TENANT;
    var file = contracts.download(id, version, auth.current(authentication).getId(), role);
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + file.filename())
        .contentType(MediaType.APPLICATION_PDF)
        .body(file.content());
  }

  private String show(Long id, Authentication authentication, Role role, Model model) {
    Long actorId = auth.current(authentication).getId();
    var page = contracts.view(id, actorId, role);
    model.addAttribute("contractPage", page);
    var draft = new Forms.ContractDraft();
    if (page.current() != null) draft.setContent(page.current().content());
    model.addAttribute("draftForm", draft);
    model.addAttribute("signatureForm", signatureForm(page));
    model.addAttribute("ownerRoute", role == Role.LANDLORD);
    return "rental/contract";
  }

  private Forms.ContractSignature signatureForm(RentalContractService.ContractPage page) {
    var form = new Forms.ContractSignature();
    if (page.current() != null) {
      form.setVersionNumber(page.current().number());
      form.setContentSha256(page.current().contentSha256());
    }
    return form;
  }
}
