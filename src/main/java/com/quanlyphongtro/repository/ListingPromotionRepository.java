package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.ListingPromotion;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface ListingPromotionRepository extends JpaRepository<ListingPromotion, Long> {
  Optional<ListingPromotion> findByRoomId(Long id);
}
