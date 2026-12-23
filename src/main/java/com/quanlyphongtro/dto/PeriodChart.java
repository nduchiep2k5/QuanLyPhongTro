package com.quanlyphongtro.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record PeriodChart(List<Point> points, boolean stacked) {
  public record Point(String label, String period, LocalDate from, LocalDate to, BigDecimal first, BigDecimal second) {}

  public BigDecimal max() {
    return points.stream()
        .map(p -> stacked ? p.first().add(p.second()) : p.first().max(p.second()))
        .reduce(BigDecimal.ZERO, BigDecimal::max);
  }
}
