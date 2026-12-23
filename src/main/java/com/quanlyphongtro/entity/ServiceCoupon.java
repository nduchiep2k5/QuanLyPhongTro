package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "service_coupons")
public class ServiceCoupon extends BaseEntity {
  private String code;
  private int percentOff;
  private LocalDate validUntil;
  private boolean enabled;
}
