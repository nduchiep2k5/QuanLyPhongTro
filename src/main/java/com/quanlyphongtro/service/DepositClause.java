package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.RentalDeposit;
import com.quanlyphongtro.enums.PaymentMethod;
import java.util.*;

final class DepositClause {
  private static final String[] DIGITS = "không một hai ba bốn năm sáu bảy tám chín".split(" ");
  private static final String[] UNITS = {"", " nghìn", " triệu", " tỷ"};

  private DepositClause() {}

  static String content(RentalDeposit d) {
    var terms = d.getTerms();
    String amount = d.getAmount().toPlainString() + " VND";
    return "TIỀN CỌC ĐÃ XÁC NHẬN #" + d.getId()
        + "\nTiền đặt cọc: " + amount + " (" + amountInWords(d) + " đồng)"
        + "\nĐã thanh toán: " + amount + " ngày " + DepositService.time(d.getPaidAt())
        + " (giờ Việt Nam) qua " + (d.getMethod() == PaymentMethod.CASH ? "thanh toán trực tiếp" : d.getMethod().name())
        + "\nHoàn trả: " + terms.getRefundTerms().replace("\r\n", "\n").replace('\r', '\n')
        + "\nKhấu trừ: " + terms.getDeductionTerms().replace("\r\n", "\n").replace('\r', '\n')
        + "\nThời hạn hoàn trả: " + terms.getRefundDays() + " ngày kể từ khi kết thúc thuê hoặc hủy giữ phòng.";
  }

  // Older listings allowed two fractional digits.
  private static String amountInWords(RentalDeposit d) {
    var amount = d.getAmount().stripTrailingZeros();
    String text = amount.longValue() == 0 ? DIGITS[0] : words(amount.longValue());
    if (amount.scale() <= 0) return text;
    var decimal = amount.toPlainString();
    var fraction = new StringJoiner(" ");
    for (int i = decimal.indexOf('.') + 1; i < decimal.length(); i++)
      fraction.add(DIGITS[decimal.charAt(i) - '0']);
    return text + " phẩy " + fraction;
  }

  private static String words(long amount) {
    var parts = new ArrayDeque<String>();
    for (int i = 0; amount > 0; i++, amount /= 1000) {
      int group = (int) (amount % 1000);
      if (group == 0) continue;
      int tens = group / 10 % 10;
      int ones = group % 10;
      var words = new StringJoiner(" ");
      if (amount >= 100) words.add(DIGITS[group / 100]).add("trăm");
      if (tens > 1) words.add(DIGITS[tens]).add("mươi");
      else if (tens == 1) words.add("mười");
      else if (ones > 0 && amount >= 100) words.add("lẻ");
      if (ones > 0) words.add(ones == 1 && tens > 1 ? "mốt" :
          ones == 5 && tens > 0 ? "lăm" : DIGITS[ones]);
      parts.addFirst(words + UNITS[i]);
    }
    return String.join(" ", parts);
  }
}
