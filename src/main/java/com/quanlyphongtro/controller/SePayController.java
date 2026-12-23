package com.quanlyphongtro.controller;

import com.quanlyphongtro.service.TransferService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequiredArgsConstructor
public class SePayController {
  private final Environment env;
  private final TransferService transfers;
  private final Clock clock;
  private final JsonMapper json;

  record Receipt(String id, String gateway, String accountNumber, String code, String transferType,
      BigDecimal transferAmount) {}

  @PostMapping(value="/sepay/webhook/{bankId}", consumes="application/json")
  ResponseEntity<?> receive(@PathVariable Long bankId, @RequestBody byte[] body,
      @RequestHeader("X-SePay-Timestamp") String timestamp,
      @RequestHeader("X-SePay-Signature") String signature) throws GeneralSecurityException {
    String secret = env.getProperty("SEPAY_SECRET_" + bankId, "");
    if (secret.isBlank() || !timestamp.matches("[0-9]{10}") || body.length > 32768
        || Math.abs(clock.instant().getEpochSecond() - Long.parseLong(timestamp)) > 300)
      return ResponseEntity.status(401).build();
    var mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    mac.update((timestamp + ".").getBytes(StandardCharsets.US_ASCII));
    String expected = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
    if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
        signature.getBytes(StandardCharsets.US_ASCII))) return ResponseEntity.status(401).build();
    Receipt r;
    try {
      r = json.readValue(body, Receipt.class);
    } catch (RuntimeException invalid) {
      return ResponseEntity.badRequest().build();
    }
    if (r == null || !"in".equals(r.transferType()) || r.id() == null || r.code() == null
        || !transfers.reconcile(bankId, r.gateway(), r.accountNumber(), r.code(), r.transferAmount(), r.id()))
      return ResponseEntity.unprocessableContent().body(Map.of("success", false));
    return ResponseEntity.ok(Map.of("success", true));
  }
}
