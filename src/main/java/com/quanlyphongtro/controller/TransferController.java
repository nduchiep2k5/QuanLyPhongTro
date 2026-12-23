package com.quanlyphongtro.controller;

import com.quanlyphongtro.service.*;
import com.quanlyphongtro.enums.Role;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequiredArgsConstructor
public class TransferController {
  private final AuthService auth;
  private final TransferService service;
  private final PayoutService payouts;
  private final PlanService plans;

  private Long actor(Authentication a) {
    return auth.current(a).getId();
  }

  @GetMapping("/landlord/transfers")
  String landlord(Authentication a, Model m) {
    var id = actor(a);
    m.addAttribute("owner", true);
    m.addAttribute("accounts", payouts.mine(id));
    m.addAttribute("banks", new TreeSet<>(VietQr.BANKS.keySet()));
    m.addAttribute("history", service.history(id, true));
    m.addAttribute("receipts", service.receipts(id));
    m.addAttribute("autoMatch", plans.autoMatch(id));
    return "payments/transfers";
  }

  @GetMapping("/tenant/transfers")
  String tenant(Authentication a, Model m) {
    m.addAttribute("owner", false);
    m.addAttribute("accounts", payouts.mine(actor(a), Role.TENANT));
    m.addAttribute("banks", new TreeSet<>(VietQr.BANKS.keySet()));
    m.addAttribute("history", service.history(actor(a), false));
    return "payments/transfers";
  }

  @PostMapping("/tenant/transfers/accounts")
  String registerTenant(Authentication a, @RequestParam String bank, @RequestParam String number,
      @RequestParam String holder, @RequestParam String password, RedirectAttributes flash) {
    payouts.register(actor(a), Role.TENANT, bank, number, holder, password);
    flash.addFlashAttribute("success", "Đã gửi thông tin để quản trị viên đối chiếu.");
    return "redirect:/tenant/transfers";
  }

  @PostMapping("/tenant/transfers/accounts/{id}/prefer")
  String preferTenant(Authentication a, @PathVariable Long id, @RequestParam String password) {
    payouts.prefer(actor(a), Role.TENANT, id, password);
    return "redirect:/tenant/transfers";
  }

  @PostMapping("/landlord/transfers/accounts")
  String register(Authentication a, @RequestParam String bank, @RequestParam String number,
      @RequestParam String holder, @RequestParam String password, RedirectAttributes flash) {
    payouts.register(actor(a), bank, number, holder, password);
    flash.addFlashAttribute("success", "Đã gửi thông tin để quản trị viên đối chiếu.");
    return "redirect:/landlord/transfers";
  }

  @PostMapping("/landlord/transfers/accounts/{id}/prefer")
  String prefer(Authentication a, @PathVariable Long id, @RequestParam String password) {
    payouts.prefer(actor(a), id, password);
    return "redirect:/landlord/transfers";
  }

  @PostMapping("/admin/services/accounts/{id}")
  String review(Authentication a, @PathVariable Long id, @RequestParam boolean approved,
      @RequestParam String note, @RequestParam(required = false) ReviewAge bankAge,
      @ModelAttribute ServiceOrderFilter filter, RedirectAttributes redirect) {
    payouts.review(actor(a), id, approved, note);
    if (bankAge != null) redirect.addAttribute("bankAge", bankAge);
    filter.retain(redirect);
    return bankAge != null ? "redirect:/admin/services#bank-queue" : "redirect:/admin/services";
  }

  @PostMapping("/tenant/transfers/{kind:bill|deposit}/{id}")
  String open(Authentication a, @PathVariable String kind, @PathVariable Long id) {
    return "redirect:/tenant/transfers/" + service.open(actor(a), kind, id);
  }

  @GetMapping("/tenant/transfers/{id}")
  String detail(Authentication a, @PathVariable Long id, Model m) {
    m.addAttribute("d", service.view(actor(a), id));
    return "payments/qr";
  }

  @GetMapping("/tenant/transfers/{id}/qr.png")
  ResponseEntity<byte[]> image(Authentication a, @PathVariable Long id) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG)
        .body(service.image(actor(a), id));
  }

  @PostMapping("/tenant/transfers/{id}/report")
  String report(Authentication a, @PathVariable Long id) {
    service.report(actor(a), id);
    return "redirect:/tenant/transfers/" + id;
  }

  @PostMapping("/landlord/transfers/{id}/confirm")
  String confirm(Authentication a, @PathVariable Long id, @RequestParam String bankRef,
      RedirectAttributes flash) {
    service.confirm(actor(a), id, bankRef);
    flash.addFlashAttribute("success", "Đã xác nhận tiền vào tài khoản.");
    return "redirect:/landlord/transfers";
  }

  @PostMapping("/landlord/transfers/{id}/resolve")
  String resolve(Authentication a, @PathVariable Long id, @RequestParam String note) {
    service.resolve(actor(a), id, note);
    return "redirect:/landlord/transfers";
  }
}
