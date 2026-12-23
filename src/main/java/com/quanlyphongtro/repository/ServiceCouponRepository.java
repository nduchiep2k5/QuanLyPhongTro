package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.ServiceCoupon;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface ServiceCouponRepository extends JpaRepository<ServiceCoupon, Long> {
  Optional<ServiceCoupon> findByCode(String code);
}
