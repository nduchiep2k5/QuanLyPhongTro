package com.quanlyphongtro.repository;

import com.quanlyphongtro.entity.PayoutAccount;
import java.time.*;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface PayoutAccountRepository extends JpaRepository<PayoutAccount, Long> {
  List<PayoutAccount> findByOwnerIdOrderByIdDesc(Long id);
  Optional<PayoutAccount> findByOwnerIdAndPreferredTrue(Long id);
  List<PayoutAccount> findByStateOrderById(String state);
}
