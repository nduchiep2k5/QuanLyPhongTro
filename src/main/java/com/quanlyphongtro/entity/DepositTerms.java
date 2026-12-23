package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

@Getter
@Setter
@Embeddable
public class DepositTerms {
  @Min(value = 1, message = "Cần ít nhất 1 giờ để thanh toán.")
  @Max(value = 720, message = "Thời hạn thanh toán tối đa 720 giờ.") private int paymentHours = 24;
  @Min(value = 1, message = "Thời hạn tối thiểu 1 ngày.")
  @Max(value = 365, message = "Thời hạn tối đa 365 ngày.") private int holdDays = 7;
  @Min(value = 1, message = "Thời hạn tối thiểu 1 ngày.")
  @Max(value = 365, message = "Thời hạn tối đa 365 ngày.") private int refundDays = 7;

  @NotBlank(message = "Vui lòng nhập điều khoản tiền cọc.")
  @Size(max = 500, message = "Điều khoản tối đa 500 ký tự.") @Column(length = 500)
  private String refundTerms = "Hoàn số dư khi hết giữ phòng hoặc kết thúc thuê sau khi đối chiếu công nợ.";

  @NotBlank(message = "Vui lòng nhập điều khoản tiền cọc.")
  @Size(max = 500, message = "Điều khoản tối đa 500 ký tự.") @Column(length = 500)
  private String deductionTerms = "Chỉ trừ công nợ và thiệt hại có chứng từ theo thỏa thuận.";
}
