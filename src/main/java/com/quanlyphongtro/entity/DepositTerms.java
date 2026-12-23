package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.*;

@Getter
@Setter
@Embeddable
public class DepositTerms {
  @Min(1) @Max(720) private int paymentHours = 24;
  @Min(1) @Max(365) private int holdDays = 7;
  @Min(1) @Max(365) private int refundDays = 7;

  @NotBlank @Size(max = 500) @Column(length = 500)
  private String refundTerms = "Hoàn số dư khi hết giữ phòng hoặc kết thúc thuê sau khi đối chiếu công nợ.";

  @NotBlank @Size(max = 500) @Column(length = 500)
  private String deductionTerms = "Chỉ trừ công nợ và thiệt hại có chứng từ theo thỏa thuận.";
}
