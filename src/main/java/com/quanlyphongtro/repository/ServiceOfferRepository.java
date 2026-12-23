package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.ServiceOffer;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface ServiceOfferRepository extends JpaRepository<ServiceOffer, Long> {
  Optional<ServiceOffer> findByCode(String code);
}
