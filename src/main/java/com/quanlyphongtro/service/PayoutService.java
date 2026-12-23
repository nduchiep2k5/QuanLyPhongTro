package com.quanlyphongtro.service;

import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.Role;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@RequiredArgsConstructor
public class PayoutService {
  private final AccountRepository accounts;
  private final PayoutAccountRepository banks;
  private final AccessService access;
  private final PasswordEncoder passwords;

  private void authenticate(Long owner, Role role, String password) {
    accounts.lock(owner).orElseThrow(AccessService::missing);
    if (!passwords.matches(password, access.role(owner, role).getPasswordHash()))
      throw new BusinessException("Mật khẩu xác nhận không đúng.");
  }

  public PayoutAccount register(Long owner, String bank, String number, String name, String password) {
    return register(owner, Role.LANDLORD, bank, number, name, password);
  }

  public PayoutAccount register(Long owner, Role role, String bank, String number, String name, String password) {
    authenticate(owner, role, password);
    if (!VietQr.BANKS.containsKey(bank) || !number.matches("[0-9]{4,19}")
        || !name.strip().matches("[\\p{L}\\p{M}0-9 .&'-]{2,100}"))
      throw new BusinessException("Kiểm tra ngân hàng, số tài khoản và tên người thụ hưởng.");
    if (banks.findByOwnerIdOrderByIdDesc(owner).stream().anyMatch(b -> b.getBank().equals(bank)
        && b.getAccountNumber().equals(number) && !b.getState().equals("REJECTED")))
      throw new BusinessException("Tài khoản đã đăng ký.");
    var b = new PayoutAccount();
    b.setOwnerId(owner);
    b.setBank(bank);
    b.setAccountNumber(number);
    b.setHolder(name.strip().toUpperCase(Locale.ROOT));
    b.setState("PENDING");
    return banks.save(b);
  }

  public void review(Long admin, Long id, boolean approved, String note) {
    access.role(admin, Role.ADMIN);
    var b = banks.findById(id).orElseThrow(AccessService::missing);
    accounts.lock(b.getOwnerId()).orElseThrow();
    if (!"PENDING".equals(b.getState()) || note.isBlank() || note.length() > 255)
      throw new BusinessException("Cần tài khoản chờ duyệt và ghi chú đối chiếu.");
    b.setReviewerId(admin);
    b.setReviewNote(note);
    b.setState(approved ? "VERIFIED" : "REJECTED");
    if (approved && banks.findByOwnerIdAndPreferredTrue(b.getOwnerId()).isEmpty()) b.setPreferred(true);
  }

  public void prefer(Long owner, Long id, String password) {
    prefer(owner, Role.LANDLORD, id, password);
  }

  public void prefer(Long owner, Role role, Long id, String password) {
    authenticate(owner, role, password);
    var b = banks.findById(id).orElseThrow(AccessService::missing);
    if (!b.getOwnerId().equals(owner) || !"VERIFIED".equals(b.getState())) throw AccessService.forbidden();
    banks.findByOwnerIdAndPreferredTrue(owner).ifPresent(previous -> previous.setPreferred(false));
    banks.flush();
    b.setPreferred(true);
  }

  public List<PayoutAccount> mine(Long id) {
    return mine(id, Role.LANDLORD);
  }

  public List<PayoutAccount> mine(Long id, Role role) {
    access.role(id, role);
    return banks.findByOwnerIdOrderByIdDesc(id);
  }

  public record Review(PayoutAccount bank, String name, String email) {}

  public List<Review> pending(Long id) {
    access.role(id, Role.ADMIN);
    return banks.findByStateOrderById("PENDING").stream().map(b -> {
      var owner = accounts.findById(b.getOwnerId()).orElseThrow();
      return new Review(b, owner.getFullName(), owner.getEmail());
    }).toList();
  }
}
