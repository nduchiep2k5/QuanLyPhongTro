package com.quanlyphongtro.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import lombok.*;

@Getter
@Setter
@Entity
@Table(name = "listing_promotions")
public class ListingPromotion extends BaseEntity {
  @OneToOne(fetch = FetchType.LAZY, optional = false)
  private Room room;

  public int rank(Instant now) {
    if (premiumUntil != null && premiumUntil.isAfter(now)) return 3;
    if (vipUntil != null && vipUntil.isAfter(now)) return 2;
    return featuredUntil != null && featuredUntil.isAfter(now) ? 1 : 0;
  }
  private Instant featuredUntil;
  private Instant vipUntil;
  private Instant premiumUntil;
  private Instant bumpedAt;
}
