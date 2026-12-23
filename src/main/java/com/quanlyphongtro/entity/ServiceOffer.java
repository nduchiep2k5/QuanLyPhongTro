package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "service_offers")
public class ServiceOffer extends BaseEntity {
  private String code;
  private String title;
  @Column(precision = 14, scale = 2)
  private BigDecimal price;
  private int days;
  private int roomLimit;
  private boolean enabled;
}
