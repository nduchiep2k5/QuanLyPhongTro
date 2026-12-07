package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "rental_contracts")
public class RentalContract extends BaseEntity {
  @OneToOne(fetch = FetchType.LAZY)
  @JoinColumn(nullable = false, unique = true)
  private Tenancy tenancy;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(nullable = false)
  private Account createdBy;

  @Column(nullable = false)
  private int currentVersionNumber = 1;
}
