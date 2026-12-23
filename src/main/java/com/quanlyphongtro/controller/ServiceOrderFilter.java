package com.quanlyphongtro.controller;

import com.quanlyphongtro.entity.ServiceOrder;
import com.quanlyphongtro.exception.BusinessException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

public record ServiceOrderFilter(Status orderStatus, LocalDate orderFrom, LocalDate orderTo, Boolean reviewOnly) {
  public enum Status { ALL, PAID, REVIEW, REFUNDED }

  public Status status() {
    if (orderStatus != null) return orderStatus;
    return Boolean.TRUE.equals(reviewOnly) ? Status.REVIEW : Status.ALL;
  }

  List<ServiceOrder> apply(List<ServiceOrder> orders, ZoneId zone) {
    if (orderFrom != null && orderTo != null && orderFrom.isAfter(orderTo))
      throw new BusinessException("Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.");
    var from = orderFrom == null ? null : orderFrom.atStartOfDay(zone).toInstant();
    var until = orderTo == null || orderTo.equals(LocalDate.MAX) ? null
        : orderTo.plusDays(1).atStartOfDay(zone).toInstant();
    var state = status();
    return orders.stream()
        .filter(order -> state == Status.ALL || state.name().equals(order.getState()))
        .filter(order -> from == null || !order.getCreatedAt().isBefore(from))
        .filter(order -> until == null || order.getCreatedAt().isBefore(until))
        .toList();
  }

  public boolean applied() {
    return status() != Status.ALL || orderFrom != null || orderTo != null;
  }

  String fileSuffix() {
    return switch (status()) {
      case ALL -> "";
      case PAID -> "_da-kich-hoat";
      case REVIEW -> "_cho-doi-soat";
      case REFUNDED -> "_da-hoan-phi";
    };
  }

  void retain(RedirectAttributes redirect) {
    if (status() != Status.ALL) redirect.addAttribute("orderStatus", status());
    if (orderFrom != null) redirect.addAttribute("orderFrom", orderFrom);
    if (orderTo != null) redirect.addAttribute("orderTo", orderTo);
  }
}
