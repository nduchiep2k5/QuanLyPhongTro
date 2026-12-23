package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.OwnerPlan;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface OwnerPlanRepository extends JpaRepository<OwnerPlan, Long> {
  Optional<OwnerPlan> findByOwnerId(Long id);
  List<OwnerPlan> findByExpiresAtBetween(Instant start, Instant end);
}
