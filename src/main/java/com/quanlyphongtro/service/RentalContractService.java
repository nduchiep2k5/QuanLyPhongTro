package com.quanlyphongtro.service;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;

@Service
@RequiredArgsConstructor
@Transactional
public class RentalContractService {
  private static final String CONFIRMATION =
      "Tôi xác nhận đã đọc và đồng ý với nội dung của phiên bản hợp đồng này.";

  private final TenancyRepository tenancies;
  private final RoomRepository rooms;
  private final RentalDepositRepository deposits;
  private final java.time.Clock clock;
  private final RentalContractRepository contracts;
  private final RentalContractVersionRepository versions;
  private final RentalContractSignatureRepository signatures;
  private final ListingRepository listings;
  private final AccessService access;
  private final PasswordEncoder passwordEncoder;

  public record SignatureView(
      String role,
      String signerName,
      String signerEmail,
      Instant signedAt,
      Instant reauthenticatedAt,
      String contentSha256,
      String authenticationMethod,
      String confirmationText) {}

  public record VersionView(
      int number,
      String content,
      String contentSha256,
      String createdBy,
      Instant createdAt,
      List<SignatureView> signatures) {
    public boolean fullySigned() {
      return signatures.stream().anyMatch(s -> s.role().equals("LANDLORD"))
          && signatures.stream().anyMatch(s -> s.role().equals("TENANT"));
    }

    public boolean signedBy(String role) {
      return signatures.stream().anyMatch(s -> s.role().equals(role));
    }
  }

  public record ContractPage(
      Long tenancyId,
      String tenancyStatus,
      boolean eligible,
      boolean owner,
      VersionView current,
      List<VersionView> history) {}

  public record ContractFile(String filename, byte[] content) {}

  @Transactional(readOnly = true)
  public ContractPage view(Long tenancyId, Long actorId, Role routeRole) {
    var tenancy = tenancies.findById(tenancyId).orElseThrow(AccessService::missing);
    boolean owner = participant(tenancy, actorId, routeRole);
    var contract = contracts.findByTenancyId(tenancyId).orElse(null);
    if (contract == null)
      return new ContractPage(tenancyId, tenancy.getStatus().name(), eligible(tenancy), owner, null, List.of());
    var history = versions.findByContractIdOrderByVersionNumberDesc(contract.getId()).stream()
        .map(this::versionView).toList();
    var current = history.stream()
        .filter(v -> v.number() == contract.getCurrentVersionNumber()).findFirst()
        .orElseThrow(AccessService::missing);
    return new ContractPage(tenancyId, tenancy.getStatus().name(), eligible(tenancy), owner, current, history);
  }

  public ContractPage createDraft(Long tenancyId, Long actorId) {
    rooms.lock(tenancies.roomIdFor(tenancyId).orElseThrow(AccessService::missing))
        .orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    requireOwner(tenancy, actorId);
    requireEligible(tenancy);
    var existing = contracts.findByTenancyId(tenancyId).orElse(null);
    if (existing != null) return view(tenancyId, actorId, Role.LANDLORD);

    var owner = access.role(actorId, Role.LANDLORD);
    var contract = new RentalContract();
    contract.setTenancy(tenancy);
    contract.setCreatedBy(owner);
    contract.setCurrentVersionNumber(1);
    contract = contracts.saveAndFlush(contract);
    saveVersion(contract, 1, initialContent(tenancy), owner);
    return view(tenancyId, actorId, Role.LANDLORD);
  }

  public ContractPage createRevision(Long tenancyId, Long actorId, String rawContent) {
    rooms.lock(tenancies.roomIdFor(tenancyId).orElseThrow(AccessService::missing))
        .orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    requireOwner(tenancy, actorId);
    requireEligible(tenancy);
    var contract = contracts.lockByTenancyId(tenancyId).orElseThrow(AccessService::missing);
    var latest = versions.findByContractIdAndVersionNumber(
        contract.getId(), contract.getCurrentVersionNumber()).orElseThrow(AccessService::missing);
    String content = normalize(rawContent);
    var deposit = deposits.findByTenancyId(tenancyId);
    if (deposit.isPresent() && !content.contains(DepositClause.content(deposit.get())))
      throw new BusinessException("Giữ nguyên mục tiền cọc đã xác nhận trong phiên bản mới.");
    if (content.equals(latest.getContent()))
      return view(tenancyId, actorId, Role.LANDLORD);
    int number = contract.getCurrentVersionNumber() + 1;
    saveVersion(contract, number, content, access.role(actorId, Role.LANDLORD));
    contract.setCurrentVersionNumber(number);
    contracts.save(contract);
    return view(tenancyId, actorId, Role.LANDLORD);
  }

  public ContractPage sign(
      Long tenancyId, Long actorId, Role routeRole, Forms.ContractSignature form) {
    rooms.lock(tenancies.roomIdFor(tenancyId).orElseThrow(AccessService::missing))
        .orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    participant(tenancy, actorId, routeRole);
    requireEligible(tenancy);
    if (!form.isConfirmed())
      throw new BusinessException("Hãy xác nhận bạn đã đọc nội dung phiên bản hiện tại.");
    String password = form.getCurrentPassword();
    if (password == null || password.isBlank()
        || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new BusinessException("Nhập lại mật khẩu tài khoản để xác nhận.");
    var signer = access.role(actorId, routeRole);
    if (!passwordEncoder.matches(password, signer.getPasswordHash()))
      throw new BusinessException("Mật khẩu xác thực lại không đúng.");

    var contract = contracts.lockByTenancyId(tenancyId).orElseThrow(AccessService::missing);
    var current = versions.findByContractIdAndVersionNumber(
        contract.getId(), contract.getCurrentVersionNumber()).orElseThrow(AccessService::missing);
    String actualHash = sha256(current.getContent());
    if (!actualHash.equals(current.getContentSha256()))
      throw new BusinessException("Không thể xác minh tính toàn vẹn nội dung hợp đồng.");
    if (form.getVersionNumber() != current.getVersionNumber()
        || !actualHash.equals(form.getContentSha256()))
      throw new BusinessException("Hợp đồng đã có phiên bản mới. Tải lại và đọc nội dung trước khi ký.");
    if (signatures.existsByContractVersionIdAndSignerRole(current.getId(), routeRole))
      throw new BusinessException("Bạn đã xác nhận phiên bản hợp đồng này rồi.");

    Instant now = Instant.now();
    var signature = new RentalContractSignature();
    signature.setContractVersion(current);
    signature.setSigner(signer);
    signature.setSignerName(signer.getFullName());
    signature.setSignerEmail(signer.getEmail());
    signature.setSignerRole(routeRole);
    signature.setSignedAt(now);
    signature.setReauthenticatedAt(now);
    signature.setContentSha256(actualHash);
    signature.setAuthenticationMethod("PASSWORD");
    signature.setConfirmationText(CONFIRMATION);
    signatures.save(signature);
    if (tenancy.getStatus() == TenancyStatus.PENDING_MOVE_IN
        && deposits.findByTenancyId(tenancyId).isPresent()
        && signatures.existsByContractVersionIdAndSignerRole(current.getId(),
            routeRole == Role.LANDLORD ? Role.TENANT : Role.LANDLORD)) {
      requireEligible(tenancy);
      tenancy.setActualStartDate(tenancy.getPlannedStartDate().isAfter(RentalService.today())
          ? tenancy.getPlannedStartDate() : RentalService.today());
      tenancy.setStatus(TenancyStatus.ACTIVE);
      tenancy.getRoom().setStatus(RoomStatus.OCCUPIED);
    }
    return view(tenancyId, actorId, routeRole);
  }

  @Transactional(readOnly = true)
  public ContractFile download(Long tenancyId, int versionNumber, Long actorId, Role routeRole) {
    var tenancy = tenancies.findById(tenancyId).orElseThrow(AccessService::missing);
    participant(tenancy, actorId, routeRole);
    var contract = contracts.findByTenancyId(tenancyId).orElseThrow(AccessService::missing);
    var version = versions.findByContractIdAndVersionNumber(contract.getId(), versionNumber)
        .orElseThrow(AccessService::missing);
    var events = signatures.findByContractVersionIdOrderBySignedAtAsc(version.getId());
    if (events.stream().noneMatch(s -> s.getSignerRole() == Role.LANDLORD)
        || events.stream().noneMatch(s -> s.getSignerRole() == Role.TENANT))
      throw new BusinessException("Chỉ tải được phiên bản đã được cả hai bên xác nhận.");
    if (!sha256(version.getContent()).equals(version.getContentSha256())
        || events.stream().anyMatch(s -> !version.getContentSha256().equals(s.getContentSha256())))
      throw new BusinessException("Không thể xác minh tính toàn vẹn nội dung hợp đồng.");

    StringBuilder document = new StringBuilder(version.getContent());
    document.append("\n\n--- LỊCH SỬ XÁC NHẬN TRONG ỨNG DỤNG ---\n")
        .append("Phiên bản: ").append(version.getVersionNumber()).append('\n')
        .append("SHA-256 nội dung: ").append(version.getContentSha256()).append('\n')
        .append("Hình thức: xác nhận trong ứng dụng sau khi nhập lại mật khẩu; không phải chữ ký số được chứng thực.\n");
    for (var event : events)
      document.append(event.getSignerRole()).append(": ").append(event.getSignerName())
          .append(" <").append(event.getSignerEmail()).append(">; ký lúc ")
          .append(event.getSignedAt()).append("; xác thực lại lúc ")
          .append(event.getReauthenticatedAt()).append("; hash ")
          .append(event.getContentSha256()).append("; xác nhận: ")
          .append(event.getConfirmationText()).append('\n');
    return new ContractFile(
        "hop-dong-ho-so-" + tenancyId + "-v" + versionNumber + ".pdf",
        ContractPdf.render(document.toString()));
  }

  private VersionView versionView(RentalContractVersion version) {
    var events = signatures.findByContractVersionIdOrderBySignedAtAsc(version.getId()).stream()
        .map(s -> new SignatureView(
            s.getSignerRole().name(), s.getSignerName(), s.getSignerEmail(),
            s.getSignedAt(), s.getReauthenticatedAt(), s.getContentSha256(),
            s.getAuthenticationMethod(), s.getConfirmationText()))
        .toList();
    return new VersionView(version.getVersionNumber(), version.getContent(), version.getContentSha256(),
        version.getCreatedBy().getFullName(), version.getCreatedAt(), events);
  }

  private void saveVersion(RentalContract contract, int number, String rawContent, Account author) {
    String content = normalize(rawContent);
    var version = new RentalContractVersion();
    version.setContract(contract);
    version.setVersionNumber(number);
    version.setContent(content);
    version.setContentSha256(sha256(content));
    version.setCreatedBy(author);
    versions.save(version);
  }

  private String initialContent(Tenancy tenancy) {
    var room = tenancy.getRoom();
    var owner = room.getLandlord();
    var tenant = tenancy.getTenant();
    String listingTitle = listings.findByRoomId(room.getId()).map(Listing::getTitle).orElse(room.getCode());
    return "HỢP ĐỒNG THUÊ PHÒNG — BẢN DỰ THẢO\n"
        + "Ngày lập: " + RentalService.today() + "\n"
        + "Mã hồ sơ thuê: " + tenancy.getId() + "\n\n"
        + "BÊN CHO THUÊ (Bên A)\n"
        + "Họ tên: " + owner.getFullName() + "\nEmail: " + owner.getEmail()
        + phoneLine(owner.getPhone()) + "\n\n"
        + "BÊN THUÊ (Bên B)\n"
        + "Họ tên: " + tenant.getFullName() + "\nEmail: " + tenant.getEmail()
        + phoneLine(tenant.getPhone()) + "\n\n"
        + "PHÒNG THUÊ\n"
        + "Mã phòng: " + room.getCode() + "\nTin phòng: " + listingTitle + "\n"
        + "Địa chỉ theo hồ sơ thuê: " + tenancy.getRoomAddressSnapshot() + "\n"
        + "Ngày dự kiến bắt đầu thuê: " + tenancy.getPlannedStartDate() + "\n\n"
        + "GIÁ VÀ TIỀN CỌC\n"
        + "Tiền thuê: " + tenancy.getMonthlyRentSnapshot().toPlainString() + " VND/tháng\n"
        + deposits.findByTenancyId(tenancy.getId()).map(DepositClause::content)
            .orElse("Tiền đặt cọc: " + tenancy.getDepositSnapshot().toPlainString() + " VND") + "\n\n"
        + "ĐIỀU KHOẢN\n"
        + "1. Các bên đối chiếu thông tin phòng, ngày bắt đầu thuê, tiền thuê và tiền cọc nêu trên.\n"
        + "2. Hai bên thống nhất các chi phí, thời hạn thuê, quyền và nghĩa vụ còn lại trước khi xác nhận.\n"
        + "3. Nội dung xác nhận trong ứng dụng được lưu cùng phiên bản, mã băm SHA-256, tài khoản và thời điểm xác nhận.\n"
        + "4. Mọi thay đổi nội dung được lưu thành phiên bản mới và cần hai bên xác nhận lại.\n\n"
        + "Đây là bản dự thảo để hai bên rà soát. Việc xác nhận trong ứng dụng không phải chữ ký số được chứng thực.\n";
  }

  private static String phoneLine(String phone) {
    return phone == null || phone.isBlank() ? "" : "\nĐiện thoại: " + phone;
  }

  private static String normalize(String raw) {
    if (raw == null) throw new BusinessException("Nội dung hợp đồng không được để trống.");
    String content = raw.replace("\r\n", "\n").replace('\r', '\n').strip();
    if (content.isBlank() || content.length() > 50000)
      throw new BusinessException("Nội dung hợp đồng phải có từ 1 đến 50.000 ký tự.");
    return content;
  }

  private static String sha256(String content) {
    try {
      return HexFormat.of().formatHex(
          MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private boolean participant(Tenancy tenancy, Long actorId, Role routeRole) {
    if (routeRole == Role.LANDLORD && tenancy.getRoom().getLandlord().getId().equals(actorId)) {
      access.role(actorId, Role.LANDLORD);
      return true;
    }
    if (routeRole == Role.TENANT && tenancy.getTenant().getId().equals(actorId)) {
      access.role(actorId, Role.TENANT);
      return false;
    }
    throw AccessService.missing();
  }

  private void requireOwner(Tenancy tenancy, Long actorId) {
    access.owner(tenancy.getRoom(), actorId);
  }

  private void requireEligible(Tenancy tenancy) {
    if (!eligible(tenancy))
      throw new BusinessException("Cần hồ sơ còn hiệu lực và đã thanh toán nếu phòng yêu cầu đặt cọc.");
  }

  private boolean eligible(Tenancy tenancy) {
    return deposits.findByTenancyId(tenancy.getId())
            .map(d -> d.getStatus() == DepositStatus.PAID && (tenancy.getStatus() == TenancyStatus.ACTIVE
                || clock.instant().isBefore(d.getHoldUntil()))).orElse(true)
        && tenancy.getRequest().getStatus() == RequestStatus.ACCEPTED
        && (tenancy.getStatus() == TenancyStatus.PENDING_MOVE_IN
            || tenancy.getStatus() == TenancyStatus.ACTIVE);
  }
}
