package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "rental_renewals")
public class RentalRenewal extends BaseEntity {
  public enum State { REQUESTED, SIGNING, SIGNED, REJECTED }

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  private Tenancy tenancy;
  private LocalDate startsOn;
  private LocalDate endsOn;
  @Column(precision = 14, scale = 2)
  private BigDecimal monthlyRent;
  @Column(precision = 14, scale = 2)
  private BigDecimal agreedDeposit;
  @Enumerated(EnumType.STRING)
  private State state;
  private Integer contractVersion;
  private String response;
}
