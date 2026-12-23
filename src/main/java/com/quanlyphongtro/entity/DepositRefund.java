package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "deposit_refunds")
public class DepositRefund extends BaseEntity {
  public enum State { OPEN, REPORTED, DISPUTED, RECEIVED, CANCELLED }

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  private RentalDeposit deposit;
  @Column(precision = 14, scale = 2)
  private BigDecimal amount;
  private String bank;
  private String accountNumber;
  private String holder;
  private String reference;
  @Enumerated(EnumType.STRING)
  private State state;
  private String bankReference;
  private String note;
}
