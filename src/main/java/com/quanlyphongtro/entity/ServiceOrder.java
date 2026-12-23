package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "service_orders")
public class ServiceOrder extends BaseEntity {
  private Long ownerId;
  private Long roomId;
  private String product;
  private String title;
  private int days;
  private int roomLimit;
  @Column(precision = 14, scale = 2)
  private BigDecimal listPrice;
  @Column(precision = 14, scale = 2)
  private BigDecimal amount;
  private String coupon;
  private String reference;
  private Instant expiresAt;
  private String state;
  private String transactionNo;
  private String resultCode;
  private Instant processedAt;
  private String resolution;

  public String stateAt(Instant now) {
    return "PENDING".equals(state) && !expiresAt.isAfter(now) ? "EXPIRED" : state;
  }
}
