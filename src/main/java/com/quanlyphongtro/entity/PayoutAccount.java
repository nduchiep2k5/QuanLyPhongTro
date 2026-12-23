package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "payout_accounts")
public class PayoutAccount extends BaseEntity {
  private Long ownerId;
  private String bank;
  private String accountNumber;
  private String holder;
  private String state;
  private boolean preferred;
  private Long reviewerId;
  private String reviewNote;
}
