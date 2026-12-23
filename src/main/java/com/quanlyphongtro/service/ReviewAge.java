package com.quanlyphongtro.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.stream.Stream;

public enum ReviewAge {
  UNDER_DAY("Dưới 24 giờ", "duoi-24-gio"),
  ONE_TO_THREE_DAYS("1–3 ngày", "1-den-3-ngay"),
  OVER_THREE_DAYS("Trên 3 ngày", "tren-3-ngay");

  private final String label;
  private final String fileTag;

  ReviewAge(String label, String fileTag) {
    this.label = label;
    this.fileTag = fileTag;
  }

  public String label() {
    return label;
  }

  public String fileTag() {
    return fileTag;
  }

  public static ReviewAge at(Instant since, Instant now) {
    var elapsed = Duration.between(since, now);
    if (elapsed.compareTo(Duration.ofDays(1)) < 0) return UNDER_DAY;
    if (elapsed.compareTo(Duration.ofDays(3)) <= 0) return ONE_TO_THREE_DAYS;
    return OVER_THREE_DAYS;
  }

  public static long hours(Instant since, Instant now) {
    return Math.max(0, Duration.between(since, now).toHours());
  }

  public record Count(ReviewAge age, long value) {}

  public record Queue(List<Count> counts, long total, long max) {}

  public static Queue summarize(Stream<Instant> waitingSince, Instant now) {
    var counts = new EnumMap<ReviewAge, Long>(ReviewAge.class);
    waitingSince.forEach(since -> counts.merge(at(since, now), 1L, Long::sum));
    var groups = Arrays.stream(values()).map(age -> new Count(age, counts.getOrDefault(age, 0L))).toList();
    long total = groups.stream().mapToLong(Count::value).sum();
    return new Queue(groups, total, groups.stream().mapToLong(Count::value).max().orElse(0));
  }
}
