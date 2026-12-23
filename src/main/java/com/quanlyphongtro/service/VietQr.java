package com.quanlyphongtro.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.quanlyphongtro.entity.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;

public final class VietQr {
  private VietQr() {}

  public static final Map<String,String> BANKS = Map.ofEntries(
      Map.entry("Vietcombank", "970436"), Map.entry("BIDV", "970418"),
      Map.entry("MBBank", "970422"), Map.entry("VietinBank", "970415"),
      Map.entry("ACB", "970416"), Map.entry("Techcombank", "970407"),
      Map.entry("TPBank", "970423"), Map.entry("VPBank", "970432"),
      Map.entry("Agribank", "970405"), Map.entry("Sacombank", "970403"));

  private static String field(String id, String value) {
    return id + String.format(Locale.ROOT, "%02d", value.length()) + value;
  }

  public static String payload(PayoutAccount bank, BankTransfer transfer) {
    return payload(bank.getBank(), bank.getAccountNumber(), transfer.getAmount(), transfer.getReference());
  }

  private static String payload(String bank, String account, java.math.BigDecimal amount, String reference) {
    String recipient = field("00", BANKS.get(bank)) + field("01", account);
    String merchant = field("00", "A000000727") + field("01", recipient) + field("02", "QRIBFTTA");
    String data = "000201010212" + field("38", merchant) + "5303704"
        + field("54", amount.toBigIntegerExact().toString()) + "5802VN"
        + field("62", field("08", reference)) + "6304";
    int crc = 0xffff;
    for (char c : data.toCharArray()) {
      crc ^= c << 8;
      for (int bit = 0; bit < 8; bit++)
        crc = ((crc << 1) ^ ((crc & 0x8000) == 0 ? 0 : 0x1021)) & 0xffff;
    }
    return data + String.format(Locale.ROOT, "%04X", crc);
  }

  static byte[] png(PayoutAccount bank, BankTransfer transfer) {
    return png(payload(bank, transfer));
  }

  static byte[] png(DepositRefund refund) {
    return png(payload(refund.getBank(), refund.getAccountNumber(), refund.getAmount(), refund.getReference()));
  }

  private static byte[] png(String payload) {
    try {
      var matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 360, 360);
      var image = new BufferedImage(360, 360, BufferedImage.TYPE_BYTE_BINARY);
      for (int x = 0; x < 360; x++)
        for (int y = 0; y < 360; y++) image.setRGB(x, y, matrix.get(x, y) ? 0 : 0xffffff);
      var out = new ByteArrayOutputStream();
      ImageIO.write(image, "png", out);
      return out.toByteArray();
    } catch (java.io.IOException | com.google.zxing.WriterException ex) {
      throw new IllegalStateException("Không thể tạo mã QR.", ex);
    }
  }
}
