package com.quanlyphongtro.service;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import org.springframework.context.ApplicationEventPublisher;
import static com.quanlyphongtro.entity.RentalRenewal.State.*;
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
  private final RentalRenewalRepository renewals;
  private final BillingStatementRepository statements;
  private final ApplicationEventPublisher publisher;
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

  public record ContractAlert(Long tenancyId, String title, String message) {}

  @Transactional(readOnly = true)
  public List<ContractAlert> alertsForTenant(Long tenantId) {
    access.role(tenantId, Role.TENANT);
    LocalDate today = RentalService.today();
    return tenancies.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
        .filter(t -> t.getStatus() == TenancyStatus.ACTIVE && t.getContractEndDate() != null)
        .map(t -> {
          String title = t.getRequest().getTitleSnapshot();
          var pending = pendingRenewal(t.getId()).orElse(null);
          if (pending != null && pending.getState() == SIGNING)
            return new ContractAlert(t.getId(), title, "Phụ lục gia hạn đang chờ hai bên xác nhận.");
          var end = t.getContractEndDate();
          if (end.isBefore(today))
            return new ContractAlert(t.getId(), title, "Hợp đồng đã hết hạn vào " + displayDate(end) + ".");
          if (!end.isAfter(today.plusDays(30)))
            return new ContractAlert(t.getId(), title, "Hợp đồng có hiệu lực đến hết " + displayDate(end) + ".");
          return null;
        }).filter(Objects::nonNull).toList();
  }

  private static String displayDate(LocalDate date) {
    return date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu"));
  }

  public record Notice(String email, String path, String message) {}

  public record RenewalView(Long id, LocalDate startsOn, LocalDate endsOn,
      BigDecimal monthlyRent, BigDecimal agreedDeposit, String state, Integer contractVersion, String response) {}

  public record ContractPage(
      Long tenancyId,
      String tenancyStatus,
      boolean eligible,
      boolean owner,
      VersionView current,
      List<VersionView> history,
      LocalDate contractEndDate,
      List<RenewalView> renewals) {
    public boolean renewalPending() {
      return renewals.stream().anyMatch(r -> r.state().equals("REQUESTED") || r.state().equals("SIGNING"));
    }
  }

  public record ContractFile(String filename, byte[] content) {}

  @Transactional(readOnly = true)
  public ContractPage view(Long tenancyId, Long actorId, Role routeRole) {
    var tenancy = tenancies.findById(tenancyId).orElseThrow(AccessService::missing);
    boolean owner = participant(tenancy, actorId, routeRole);
    var contract = contracts.findByTenancyId(tenancyId).orElse(null);
    if (contract == null)
      return new ContractPage(tenancyId, tenancy.getStatus().name(), eligible(tenancy), owner, null, List.of(), tenancy.getContractEndDate(), List.of());
    var history = versions.findByContractIdOrderByVersionNumberDesc(contract.getId()).stream()
        .map(this::versionView).toList();
    var current = history.stream()
        .filter(v -> v.number() == contract.getCurrentVersionNumber()).findFirst()
        .orElseThrow(AccessService::missing);
    var requests = renewals.findByTenancyIdOrderByIdDesc(tenancyId).stream()
        .map(r -> new RenewalView(r.getId(), r.getStartsOn(), r.getEndsOn(), r.getMonthlyRent(),
            r.getAgreedDeposit(), r.getState().name(), r.getContractVersion(), r.getResponse())).toList();
    return new ContractPage(tenancyId, tenancy.getStatus().name(), eligible(tenancy), owner,
        current, history, tenancy.getContractEndDate(), requests);
  }

  public ContractPage createDraft(Long tenancyId, Long actorId) {
    return createDraft(tenancyId, actorId, null);
  }

  public ContractPage createDraft(Long tenancyId, Long actorId, LocalDate termEndDate) {
    rooms.lock(tenancies.roomIdFor(tenancyId).orElseThrow(AccessService::missing))
        .orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    requireOwner(tenancy, actorId);
    requireEligible(tenancy);
    var existing = contracts.findByTenancyId(tenancyId).orElse(null);
    if (existing != null) return view(tenancyId, actorId, Role.LANDLORD);

    validateTerm(tenancy, termEndDate);
    var owner = access.role(actorId, Role.LANDLORD);
    var contract = new RentalContract();
    contract.setTenancy(tenancy);
    contract.setCreatedBy(owner);
    contract.setCurrentVersionNumber(1);
    contract = contracts.saveAndFlush(contract);
    saveVersion(contract, 1, initialContent(tenancy), owner, termEndDate);
    return view(tenancyId, actorId, Role.LANDLORD);
  }

  public ContractPage createRevision(Long tenancyId, Long actorId, String rawContent) {
    return createRevision(tenancyId, actorId, rawContent, null);
  }

  public ContractPage createRevision(Long tenancyId, Long actorId, String rawContent, LocalDate termEndDate) {
    rooms.lock(tenancies.roomIdFor(tenancyId).orElseThrow(AccessService::missing))
        .orElseThrow(AccessService::missing);
    var tenancy = tenancies.lockById(tenancyId).orElseThrow(AccessService::missing);
    requireOwner(tenancy, actorId);
    requireEligible(tenancy);
    var contract = contracts.lockByTenancyId(tenancyId).orElseThrow(AccessService::missing);
    var latest = versions.findByContractIdAndVersionNumber(
        contract.getId(), contract.getCurrentVersionNumber()).orElseThrow(AccessService::missing);
    if (pendingRenewal(tenancyId).isPresent())
      throw new BusinessException("Hãy xử lý yêu cầu gia hạn trước khi tạo phiên bản khác.");
    LocalDate end = tenancy.getContractEndDate();
    if (end == null) end = termEndDate == null ? latest.getTermEndDate() : termEndDate;
    validateTerm(tenancy, end);
    String content = withTerm(rawContent, end);
    var deposit = deposits.findByTenancyId(tenancyId);
    if (deposit.isPresent() && !content.contains(DepositClause.content(deposit.get())))
      throw new BusinessException("Giữ nguyên mục tiền cọc đã xác nhận trong phiên bản mới.");
    if (content.equals(latest.getContent()))
      return view(tenancyId, actorId, Role.LANDLORD);
    publishVersion(contract, content, access.role(actorId, Role.LANDLORD), end);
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
    if (signatures.existsByContractVersionIdAndSignerRole(current.getId(),
        routeRole == Role.LANDLORD ? Role.TENANT : Role.LANDLORD)) {
      activateSignedTerms(tenancy, current);
    }
    return view(tenancyId, actorId, routeRole);
  }

  public void requestRenewal(Long tenancyId, Long tenant, LocalDate endsOn) {
    var tenancy = lockTenancy(tenancyId);
    participant(tenancy, tenant, Role.TENANT);
    requireActiveContract(tenancy);
    if (pendingRenewal(tenancyId).isPresent())
      throw new BusinessException("Hồ sơ đã có yêu cầu gia hạn đang xử lý.");
    var contract = contracts.findByTenancyId(tenancyId).orElseThrow(AccessService::missing);
    var current = versions.findByContractIdAndVersionNumber(contract.getId(),
        contract.getCurrentVersionNumber()).orElseThrow(AccessService::missing);
    if (!versionView(current).fullySigned())
      throw new BusinessException("Hợp đồng hiện tại cần được cả hai bên xác nhận.");
    LocalDate startsOn = tenancy.getContractEndDate().plusDays(1);
    if (endsOn == null || endsOn.isBefore(startsOn) || endsOn.isBefore(RentalService.today()))
      throw new BusinessException("Ngày hết hạn mới phải thuộc kỳ gia hạn và chưa qua.");
    var renewal = new RentalRenewal();
    renewal.setTenancy(tenancy);
    renewal.setStartsOn(startsOn);
    renewal.setEndsOn(endsOn);
    renewal.setState(REQUESTED);
    renewals.save(renewal);
    notifyParties(tenancy, "Người thuê đã gửi yêu cầu gia hạn đến " + endsOn + ".");
  }

  public void decideRenewal(Long id, Long actor, Long renewalId, boolean approve,
      BigDecimal monthlyRent, BigDecimal agreedDeposit, String reason) {
    var tenancy = lockTenancy(id);
    requireOwner(tenancy, actor);
    requireActiveContract(tenancy);
    var renewal = findPending(id, renewalId, REQUESTED);
    if (!approve) {
      RentalService.checkReason(reason);
      renewal.setResponse(reason.strip());
      renewal.setState(REJECTED);
      notifyParties(tenancy, "Chủ trọ đã từ chối yêu cầu gia hạn. Xem lý do trong hợp đồng.");
      return;
    }
    if (renewal.getEndsOn().isBefore(RentalService.today()))
      throw new BusinessException("Kỳ đề nghị đã qua. Hãy từ chối để người thuê gửi kỳ mới.");
    if (monthlyRent == null) monthlyRent = rentAt(tenancy, renewal.getStartsOn().minusDays(1));
    if (monthlyRent.signum() < 0 || monthlyRent.scale() > 2
        || monthlyRent.compareTo(new BigDecimal("999999999999.99")) > 0)
      throw new BusinessException("Tiền thuê đề xuất không hợp lệ.");
    ensureRentCanChange(tenancy, renewal, monthlyRent);
    var deposit = deposits.findByTenancyId(id).orElse(null);
    if (deposit == null && agreedDeposit != null && agreedDeposit.signum() != 0)
      throw new BusinessException("Hồ sơ này không có giao dịch cọc để điều chỉnh.");
    if (deposit != null) {
      var outstanding = renewals.findFirstByTenancyIdAndStateOrderByStartsOnDesc(id, SIGNED)
          .map(RentalRenewal::getAgreedDeposit).orElse(deposit.getAmount());
      if (deposit.balance().compareTo(outstanding) != 0)
        throw new BusinessException("Hãy xử lý chênh lệch cọc của kỳ gia hạn trước.");
      if (agreedDeposit == null) agreedDeposit = outstanding;
    } else {
      agreedDeposit = BigDecimal.ZERO;
    }
    if (agreedDeposit.signum() < 0 || agreedDeposit.scale() > 2
        || agreedDeposit.compareTo(new BigDecimal("999999999999.99")) > 0)
      throw new BusinessException("Mức cọc gia hạn không hợp lệ.");
    renewal.setAgreedDeposit(agreedDeposit);
    var contract = contracts.lockByTenancyId(id).orElseThrow(AccessService::missing);
    var prior = versions.findByContractIdAndVersionNumber(contract.getId(),
        contract.getCurrentVersionNumber()).orElseThrow(AccessService::missing);
    renewal.setMonthlyRent(monthlyRent);
    String content = """
        PHỤ LỤC GIA HẠN HỢP ĐỒNG THUÊ PHÒNG TRỌ

        Hồ sơ thuê số %d · Hợp đồng hoặc phụ lục phiên bản %d
        Phòng %s · %s
        Bên cho thuê: %s
        Bên thuê: %s

        Hai bên đồng ý tiếp tục thuê từ %s đến hết %s.
        Tiền thuê kể từ ngày bắt đầu kỳ gia hạn: %s đồng/tháng.
        Mức cọc của kỳ gia hạn: %s đồng. Hai bên đối chiếu và thanh toán phần chênh lệch sau khi ký.
        Các điều khoản khác tiếp tục áp dụng theo văn bản đã xác nhận.

        %s
        """.formatted(id, prior.getVersionNumber(), tenancy.getRoom().getCode(),
        tenancy.getRoomAddressSnapshot(), tenancy.getRoom().getLandlord().getFullName(),
        tenancy.getTenant().getFullName(), renewal.getStartsOn(), renewal.getEndsOn(),
        monthlyRent.toPlainString(), agreedDeposit.toPlainString(), depositContent(tenancy));
    renewal.setContractVersion(publishVersion(contract, content,
        access.role(actor, Role.LANDLORD), renewal.getEndsOn()));
    renewal.setState(SIGNING);
    notifyParties(tenancy, "Phụ lục gia hạn đã sẵn sàng để hai bên xác nhận.");
  }

  public void withdrawRenewal(Long id, Long actor, Long renewalId, String reason) {
    var tenancy = lockTenancy(id);
    participant(tenancy, actor, Role.TENANT);
    requireActiveContract(tenancy);
    var renewal = pendingRenewal(id).filter(r -> r.getId().equals(renewalId))
        .orElseThrow(AccessService::missing);
    RentalService.checkReason(reason);
    if (renewal.getState() == SIGNING) {
      var contract = contracts.lockByTenancyId(id).orElseThrow(AccessService::missing);
      int previous = versions.findByContractIdOrderByVersionNumberDesc(contract.getId()).stream()
          .filter(v -> v.getVersionNumber() < renewal.getContractVersion())
          .filter(v -> versionView(v).fullySigned()).findFirst().orElseThrow(AccessService::missing)
          .getVersionNumber();
      contract.setCurrentVersionNumber(previous);
    }
    renewal.setResponse(reason.strip());
    renewal.setState(REJECTED);
    notifyParties(tenancy, "Người thuê đã rút yêu cầu hoặc từ chối phụ lục gia hạn.");
  }

  private RentalRenewal findPending(Long id, Long renewalId, RentalRenewal.State state) {
    return pendingRenewal(id).filter(r -> r.getId().equals(renewalId) && r.getState() == state)
        .orElseThrow(AccessService::missing);
  }

  private Optional<RentalRenewal> pendingRenewal(Long tenancyId) {
    return renewals.findByTenancyIdOrderByIdDesc(tenancyId).stream()
        .filter(r -> r.getState() == REQUESTED || r.getState() == SIGNING).findFirst();
  }

  private Tenancy lockTenancy(Long id) {
    rooms.lock(tenancies.roomIdFor(id).orElseThrow(AccessService::missing))
        .orElseThrow(AccessService::missing);
    return tenancies.lockById(id).orElseThrow(AccessService::missing);
  }

  private void requireActiveContract(Tenancy tenancy) {
    requireEligible(tenancy);
    if (tenancy.getStatus() != TenancyStatus.ACTIVE || tenancy.getContractEndDate() == null)
      throw new BusinessException("Cần hồ sơ đang thuê và hợp đồng đã chốt ngày hết hạn.");
  }

  private void activateSignedTerms(Tenancy tenancy, RentalContractVersion current) {
    var renewal = pendingRenewal(tenancy.getId()).filter(r -> r.getState() == SIGNING
        && r.getContractVersion() == current.getVersionNumber()).orElse(null);
    if (renewal != null) {
      if (renewal.getEndsOn().isBefore(RentalService.today()))
        throw new BusinessException("Kỳ gia hạn đã qua. Người thuê có thể rút yêu cầu và gửi kỳ mới.");
      ensureRentCanChange(tenancy, renewal, renewal.getMonthlyRent());
      renewal.setState(SIGNED);
      notifyParties(tenancy, "Hai bên đã xác nhận gia hạn đến " + renewal.getEndsOn() + ".");
    }
    if (current.getTermEndDate() != null && !current.getTermEndDate().equals(tenancy.getContractEndDate())) {
      validateTerm(tenancy, current.getTermEndDate());
      if (tenancy.getStatus() == TenancyStatus.PENDING_MOVE_IN
          && current.getTermEndDate().isBefore(RentalService.today()))
        throw new BusinessException("Ngày hết hạn phải từ ngày nhận phòng trở đi.");
      tenancy.setContractEndDate(current.getTermEndDate());
      tenancy.setContractReminderDays(null);
    }
    if (tenancy.getStatus() == TenancyStatus.PENDING_MOVE_IN
        && deposits.findByTenancyId(tenancy.getId()).isPresent()) {
      tenancy.setActualStartDate(tenancy.getPlannedStartDate().isAfter(RentalService.today())
          ? tenancy.getPlannedStartDate() : RentalService.today());
      tenancy.setStatus(TenancyStatus.ACTIVE);
      tenancy.getRoom().setStatus(RoomStatus.OCCUPIED);
    }
  }

  private BigDecimal rentAt(Tenancy tenancy, LocalDate day) {
    return renewals.findByTenancyIdOrderByIdDesc(tenancy.getId()).stream()
        .filter(r -> r.getState() == SIGNED && !r.getStartsOn().isAfter(day))
        .max(Comparator.comparing(RentalRenewal::getStartsOn))
        .map(RentalRenewal::getMonthlyRent).orElse(tenancy.getMonthlyRentSnapshot());
  }

  private void ensureRentCanChange(Tenancy tenancy, RentalRenewal renewal, BigDecimal rate) {
    if (rate.compareTo(rentAt(tenancy, renewal.getStartsOn().minusDays(1))) != 0
        && statements.existsByTenancyIdAndStatusAndPeriodStartGreaterThanEqual(tenancy.getId(),
            BillingStatementStatus.ISSUED, YearMonth.from(renewal.getStartsOn()).atDay(1)))
      throw new BusinessException("Đã phát hành bảng kê từ kỳ gia hạn. Không thể đổi giá cho kỳ đã chốt.");
  }

  void notifyParties(Tenancy tenancy, String message) {
    String path = "/tenancies/" + tenancy.getId() + "/contract";
    publisher.publishEvent(new Notice(tenancy.getTenant().getEmail(), "/tenant" + path, message));
    publisher.publishEvent(new Notice(tenancy.getRoom().getLandlord().getEmail(), "/landlord" + path, message));
  }

  private int publishVersion(RentalContract contract, String content, Account actor, LocalDate end) {
    int number = versions.findByContractIdOrderByVersionNumberDesc(contract.getId()).getFirst()
        .getVersionNumber() + 1;
    saveVersion(contract, number, content, actor, end);
    contract.setCurrentVersionNumber(number);
    return number;
  }

  private static void validateTerm(Tenancy tenancy, LocalDate end) {
    var start = tenancy.getActualStartDate() == null ? tenancy.getPlannedStartDate() : tenancy.getActualStartDate();
    if (end != null && (end.isBefore(start) || end.getYear() > 9999))
      throw new BusinessException("Ngày hết hạn phải từ ngày bắt đầu thuê trở đi.");
  }

  private static String withTerm(String content, LocalDate end) {
    String normalized = normalize(content).replaceAll("(?m)^Ngày hết hạn theo hồ sơ: [^\r\n]*\n?", "").strip();
    return end == null ? normalized : normalized + "\n\nNgày hết hạn theo hồ sơ: " + end;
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

  private void saveVersion(RentalContract contract, int number, String rawContent, Account author,
      LocalDate termEndDate) {
    String content = normalize(withTerm(rawContent, termEndDate));
    var version = new RentalContractVersion();
    version.setContract(contract);
    version.setTermEndDate(termEndDate);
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
    var listing = listings.findByRoomId(room.getId()).orElse(null);
    String utilities = listing == null ? "" : """
        Tiền điện: %s đồng/kWh, chốt theo chỉ số công tơ cuối kỳ.
        Tiền nước: %s đồng/%s.
        Phí dịch vụ: %s đồng/tháng.
        """.formatted(listing.getElectricityUnitPrice(), listing.getWaterUnitPrice(),
        listing.getWaterBillingMethod() == WaterBillingMethod.PER_PERSON ? "người" : "m³",
        listing.getServiceFee());
    return """
        CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
        Độc lập – Tự do – Hạnh phúc

        HỢP ĐỒNG THUÊ PHÒNG TRỌ

        Ngày lập: %s · Hồ sơ thuê số %d
        Địa chỉ lập hợp đồng: %s

        1. BÊN CHO THUÊ PHÒNG TRỌ (BÊN A)
        %s

        2. BÊN THUÊ PHÒNG TRỌ (BÊN B)
        %s

        Hai bên thống nhất cho thuê 01 phòng.
        Mã phòng: %s · %s
        Địa chỉ phòng: %s
        Ngày dự kiến bắt đầu thuê: %s
        Giá thuê: %s đồng/tháng.
        %s%s

        TRÁCH NHIỆM CỦA CÁC BÊN
        Bên A tạo điều kiện để bên B thực hiện hợp đồng và cung cấp điện, nước, Wi-Fi theo thỏa thuận.
        Bên B thanh toán đầy đủ và đúng hạn các khoản đã thỏa thuận, giữ gìn vệ sinh và bảo quản tài sản.
        Bên B sửa chữa hoặc bồi thường tài sản bị hỏng, mất do mình gây ra và xin phép bên A trước khi sửa chữa, cải tạo phòng.
        Bên B tuân thủ quy định của pháp luật và địa phương, báo và xin phép bên A khi có khách ở qua đêm, đồng thời chịu trách nhiệm về hành vi của khách trong thời gian lưu trú.

        TRÁCH NHIỆM CHUNG
        Hai bên tạo điều kiện cho nhau thực hiện hợp đồng. Việc chấm dứt và bồi thường khi có vi phạm thực hiện theo thỏa thuận và quy định áp dụng.
        Khi muốn chấm dứt trước thời hạn, bên đề nghị báo cho bên kia ít nhất 30 ngày và hai bên thống nhất cách xử lý.
        Bên A hoàn số dư tiền cọc cho bên B sau khi đối chiếu theo điều khoản tiền cọc.
        Mỗi bên giữ một bản hợp đồng đã xác nhận.
        """.formatted(RentalService.today(), tenancy.getId(), tenancy.getRoomAddressSnapshot(),
        party(owner), party(tenant), room.getCode(), listingTitle, tenancy.getRoomAddressSnapshot(),
        tenancy.getPlannedStartDate(), tenancy.getMonthlyRentSnapshot().toPlainString(),
        utilities, depositContent(tenancy));
  }

  private static String party(Account account) {
    return "Ông/bà: " + account.getFullName() + " · Email: " + account.getEmail()
        + "\nNgày sinh: ……………… · Nơi đăng ký thường trú: ………………"
        + "\nCCCD/CMND: ……………… · Ngày cấp: ……………… · Nơi cấp: ………………"
        + "\nSố điện thoại: " + (account.getPhone() == null ? "………………" : account.getPhone());
  }

  private String depositContent(Tenancy tenancy) {
    return deposits.findByTenancyId(tenancy.getId()).map(DepositClause::content)
        .orElse("Tiền đặt cọc: " + tenancy.getDepositSnapshot().toPlainString() + " đồng.");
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
