package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "owner_plans")
public class OwnerPlan extends BaseEntity {
  private Long ownerId;
  private String product;
  private int roomLimit;
  private Instant expiresAt;
  @Column(precision = 14, scale = 2)
  private BigDecimal termPrice;
  private int termDays;
  private int reminderDays;
}
