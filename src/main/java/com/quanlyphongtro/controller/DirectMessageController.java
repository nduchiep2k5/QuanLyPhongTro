package com.quanlyphongtro.controller;

import com.quanlyphongtro.dto.DirectMessageViews.PollResponse;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.service.AuthService;
import com.quanlyphongtro.service.DirectMessagingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequiredArgsConstructor
public class DirectMessageController {
  private final DirectMessagingService messaging;
  private final AuthService auth;

  @PostMapping("/messages/rooms/{roomId}")
  String start(@PathVariable Long roomId, Authentication authentication) {
    var tenant = auth.current(authentication);
    Long conversationId = messaging.startForTenant(roomId, tenant.getId());
    return "redirect:/messages/" + conversationId;
  }

  @GetMapping("/messages")
  String inbox(Authentication authentication, Model model) {
    var account = auth.current(authentication);
    if (account.getRole() == Role.TENANT)
      model.addAttribute("conversations", messaging.inbox(account.getId()));
    else if (account.getRole() == Role.LANDLORD)
      model.addAttribute("conversations", messaging.landlordInbox(account.getId()));
    else throw new BusinessException(HttpStatus.FORBIDDEN, "Bạn không có hộp thư nhắn tin.");
    return "messages/inbox";
  }

  @GetMapping("/messages/{conversationId}")
  String thread(
      @PathVariable Long conversationId,
      @RequestParam(defaultValue = "0") int page,
      Authentication authentication,
      Model model) {
    var account = auth.current(authentication);
    model.addAttribute("thread", messaging.thread(conversationId, account.getId(), page));
    return "messages/thread";
  }

  @PostMapping("/messages/{conversationId}/send")
  String send(
      @PathVariable Long conversationId,
      @RequestParam String body,
      Authentication authentication) {
    var account = auth.current(authentication);
    messaging.send(conversationId, account.getId(), body);
    return "redirect:/messages/" + conversationId;
  }

  @PostMapping("/messages/{conversationId}/read")
  ResponseEntity<Void> markRead(
      @PathVariable Long conversationId,
      @RequestParam(required = false) Long throughId,
      Authentication authentication) {
    var account = auth.current(authentication);
    messaging.markRead(conversationId, account.getId(), throughId);
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/messages/{conversationId}/updates")
  @ResponseBody
  PollResponse updates(
      @PathVariable Long conversationId,
      @RequestParam(defaultValue = "0") long afterId,
      Authentication authentication) {
    var account = auth.current(authentication);
    return messaging.poll(conversationId, account.getId(), afterId);
  }
}
