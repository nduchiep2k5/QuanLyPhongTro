package com.quanlyphongtro.controller;

import com.quanlyphongtro.repository.*;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@ControllerAdvice
@RequiredArgsConstructor
public class ModelDefaults {
  private final CategoryRepository categories;
  private final AmenityRepository amenities;
  private final AccountRepository accounts;
  private final OwnerPlanRepository plans;
  private final java.time.Clock clock;

  @ModelAttribute
  void defaults(Model model, Authentication auth, HttpServletRequest request) {
    model.addAttribute("categories", categories.findAllByOrderByNameAsc());
    model.addAttribute("amenities", amenities.findAllByOrderByNameAsc());
    model.addAttribute("navigationPath", request.getRequestURI().substring(request.getContextPath().length()));
    if (auth != null)
      accounts
          .findByEmailIgnoreCase(auth.getName())
          .ifPresent(
              a -> {
                model.addAttribute("me", a);
                if (a.getRole() == com.quanlyphongtro.enums.Role.LANDLORD) {
                  var now = clock.instant();
                  plans.findByOwnerId(a.getId())
                      .map(p -> p.getExpiresAt())
                      .filter(end -> end.isAfter(now) && !end.isAfter(now.plus(java.time.Duration.ofDays(7))))
                      .ifPresent(end -> model.addAttribute("planDeadline", end));
                }
              });
  }
}
