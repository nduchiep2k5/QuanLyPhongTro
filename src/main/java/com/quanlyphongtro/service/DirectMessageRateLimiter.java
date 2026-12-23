package com.quanlyphongtro.service;

import com.quanlyphongtro.exception.BusinessException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class DirectMessageRateLimiter {
  private static final int MAX_MESSAGES = 10;
  private static final long WINDOW_MILLIS = 60_000;
  private final ConcurrentHashMap<Long, ArrayDeque<Long>> recentByAccount = new ConcurrentHashMap<>();
  private int checks;

  public synchronized void check(Long accountId) {
    long now = System.currentTimeMillis();
    var recent = recentByAccount.computeIfAbsent(accountId, ignored -> new ArrayDeque<>());
    while (!recent.isEmpty() && now - recent.peekFirst() >= WINDOW_MILLIS) recent.removeFirst();
    if (recent.size() >= MAX_MESSAGES)
      throw new BusinessException(
          HttpStatus.TOO_MANY_REQUESTS, "Bạn gửi tin quá nhanh. Vui lòng thử lại sau một phút.");
    recent.addLast(now);

    if (++checks % 256 == 0) {
      long cutoff = now - WINDOW_MILLIS;
      recentByAccount.entrySet().removeIf(
          entry -> entry.getValue().isEmpty() || entry.getValue().peekLast() < cutoff);
    }
  }
}
