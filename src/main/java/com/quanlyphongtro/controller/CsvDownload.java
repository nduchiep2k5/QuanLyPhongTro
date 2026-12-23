package com.quanlyphongtro.controller;

import com.quanlyphongtro.service.AdminService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.stream.Collectors;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

final class CsvDownload {
  private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter
      .ofPattern("uuuu-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
  private final StringBuilder content = new StringBuilder("\uFEFF");

  CsvDownload(String... headers) {
    content.append(String.join(",", headers)).append("\r\n");
  }

  void add(Object... columns) {
    content.append(Arrays.stream(columns).map(CsvDownload::cell).collect(Collectors.joining(",")))
        .append("\r\n");
  }

  ResponseEntity<byte[]> attachment(String name) {
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + ".csv\"")
        .cacheControl(CacheControl.noStore())
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .body(content.toString().getBytes(StandardCharsets.UTF_8));
  }

  static String range(LocalDate from, LocalDate to) {
    if (from == null && to == null) return "tat-ca";
    return (from == null ? "tu-dau" : from) + "_" + (to == null ? "den-nay" : to);
  }

  private static String cell(Object value) {
    if (value == null) return "";
    if (value instanceof BigDecimal amount) return amount.stripTrailingZeros().toPlainString();
    if (value instanceof Number) return value.toString();
    if (value instanceof Instant instant) return AdminService.csvCell(LOCAL_TIME.format(instant));
    return AdminService.csvCell(value.toString());
  }
}
