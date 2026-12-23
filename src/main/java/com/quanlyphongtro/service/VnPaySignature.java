package com.quanlyphongtro.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class VnPaySignature {
  private VnPaySignature() {}

  public static String sign(Map<String, String> parameters, String secret) {
    try {
      Mac mac = Mac.getInstance("HmacSHA512");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
      return HexFormat.of().formatHex(mac.doFinal(canonical(parameters).getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException("Không thể tạo chữ ký VNPAY.", e);
    }
  }

  public static boolean verify(Map<String, String> signedParameters, String secret) {
    String supplied = signedParameters.get("vnp_SecureHash");
    if (supplied == null || supplied.isBlank() || secret == null || secret.isBlank()) return false;
    SortedMap<String, String> fields = new TreeMap<>(signedParameters);
    fields.remove("vnp_SecureHash");
    fields.remove("vnp_SecureHashType");
    try {
      byte[] expected = HexFormat.of().parseHex(sign(fields, secret));
      byte[] actual = HexFormat.of().parseHex(supplied);
      return MessageDigest.isEqual(expected, actual);
    } catch (IllegalArgumentException malformedHash) {
      return false;
    }
  }

  static String canonical(Map<String, String> parameters) {
    return new TreeMap<>(parameters).entrySet().stream()
        .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
        .collect(java.util.stream.Collectors.joining("&"));
  }

  static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
