package com.quanlyphongtro;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.exception.BusinessException;
import com.quanlyphongtro.repository.*;
import com.quanlyphongtro.service.*;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles(resolver = ApplicationFlowTest.Profile.class)
class ApplicationFlowTest {
  public static class Profile implements ActiveProfilesResolver {
    public String[] resolve(Class<?> c) {
      String profile = System.getProperty("integration.profile", "test");
      if (profile.equals("postgres-test")) {
        String url = System.getenv("TEST_DB_URL");
        if (url == null || !url.matches("jdbc:postgresql://[^/]+/[^?;]+_test(\\?.*)?"))
          throw new IllegalStateException("TEST_DB_URL phải trỏ database riêng kết thúc _test.");
      }
      return new String[] {profile};
    }
  }

  @Autowired MockMvc mvc;
  @Autowired AccountRepository accounts;
  @Autowired RoomRepository rooms;
  @Autowired ListingRepository listings;
  @Autowired CategoryRepository categories;
  @Autowired AmenityRepository amenities;
  @Autowired RoomImageRepository images;
  @Autowired RentalRequestRepository requests;
  @Autowired TenancyRepository tenancies;
  @Autowired PasswordResetTokenRepository tokens;
  @Autowired ReviewRepository reviews;
  @Autowired AuthService auth;
  @Autowired ListingService listingService;
  @Autowired RoomQueryService query;
  @Autowired RentalContractService contractService;
  @Autowired BillingService billing;
  @Autowired BillingStatementRepository billingStatements;
  @Autowired PaymentReminderRepository paymentReminders;
  @Autowired PaymentReminderJob paymentReminderJob;
  @Autowired VnPayPaymentService vnpayPayments;
  @Autowired VnPayPaymentAttemptRepository vnpayAttempts;
  @Autowired DirectMessagingService directMessaging;
  @Autowired DirectConversationRepository directConversations;
  @Autowired DirectMessageRepository directMessages;
  @Autowired RentalService rentals;
  @Autowired TenantService tenants;
  @Autowired AdminService adminService;
  @Autowired PasswordEncoder encoder;
  @Autowired TransactionTemplate tx;
  Account owner, otherOwner, tenant, otherTenant, admin;
  Long roomId;

  @BeforeEach
  void fixture() {
    owner = account(Role.LANDLORD);
    otherOwner = account(Role.LANDLORD);
    tenant = account(Role.TENANT);
    otherTenant = account(Role.TENANT);
    admin = account(Role.ADMIN);
    var c = new Category();
    c.setName("Loại " + UUID.randomUUID());
    c.setActive(true);
    categories.save(c);
    var f = new Forms.RoomForm();
    f.setCategoryId(c.getId());
    f.setProvince("Hà Nội");
    f.setWard("Minh Khai");
    f.setAddressLine("Địa chỉ kiểm thử");
    f.setArea(new BigDecimal("25"));
    f.setTitle("Phòng kiểm thử");
    f.setDescription("Thông tin phòng kiểm thử");
    f.setMonthlyRent(new BigDecimal("2500000"));
    roomId = listingService.save(owner.getId(), f, List.of());
    var im = new RoomImage();
    im.setRoom(rooms.findById(roomId).orElseThrow());
    im.setStorageKey(UUID.randomUUID() + ".png");
    im.setAltText("Test");
    im.setCover(true);
    images.save(im);
    listingService.action(roomId, owner.getId(), "submit");
    var version = listings.findByRoomId(roomId).orElseThrow().getVersion();
    listingService.moderate(roomId, admin.getId(), "approve", "", version);
    listingService.action(roomId, owner.getId(), "show");
  }

  Account account(Role role) {
    var a = new Account();
    a.setEmail(UUID.randomUUID() + "@test.invalid");
    a.setFullName("Tài khoản test");
    a.setRole(role);
    a.setStatus(AccountStatus.ACTIVE);
    a.setPasswordHash(encoder.encode("DemoPassword123"));
    return accounts.save(a);
  }

  Long send(Account a) {
    var f = new Forms.Request();
    f.setRequestedMoveIn(RentalService.today());
    f.setMessage("Tôi muốn thuê phòng");
    rentals.send(roomId, a.getId(), f);
    return rentals.requests(a.getId(), false).get(0).id();
  }

  @Test
  void roomCreationSkipsLegacyCodesAcrossOwnersAndSavesMapCoordinates() throws Exception {
    long firstCandidate = rooms.nextRoomCodeNumber() + 1;
    String legacyCode = String.format(Locale.ROOT, "pt-%06d", firstCandidate);
    tx.executeWithoutResult(status -> rooms.findById(roomId).orElseThrow().setCode(legacyCode));
    var form = query.edit(roomId, owner.getId());

    mvc.perform(multipart("/landlord/rooms/save")
            .param("categoryId", form.getCategoryId().toString())
            .param("province", "Hà Nội").param("ward", "Minh Khai")
            .param("addressLine", "Địa chỉ kiểm thử bản đồ")
            .param("area", "22").param("title", "Phòng có tọa độ")
            .param("description", "Phòng mới để kiểm thử")
            .param("monthlyRent", "2500000").param("code", legacyCode)
            .param("latitude", "21.028511").param("longitude", "105.854167")
            .with(user(otherOwner.getEmail()).roles("LANDLORD")).with(csrf()))
        .andExpect(redirectedUrl("/landlord/rooms"));

    var created = rooms.findByLandlordIdOrderByCreatedAtDesc(otherOwner.getId()).getFirst();
    assertThat(created.getCode()).isEqualTo(String.format(Locale.ROOT, "PT-%06d", firstCandidate + 1));
    assertThat(created.getLatitude()).isEqualByComparingTo("21.028511");
    assertThat(created.getLongitude()).isEqualByComparingTo("105.854167");
    assertThat(rooms.findById(roomId).orElseThrow().getCode()).isEqualTo(legacyCode);

    var edit = query.edit(created.getId(), otherOwner.getId());
    edit.setTitle("Phòng đã cập nhật");
    listingService.save(otherOwner.getId(), edit, List.of());
    assertThat(rooms.findById(created.getId()).orElseThrow().getCode()).isEqualTo(created.getCode());
  }

  @Test
  void registrationNormalizesEmailAndRejectsAdmin() {
    var f = new Forms.Register();
    String email = UUID.randomUUID() + "@TEST.INVALID";
    f.setEmail(" " + email + " ");
    f.setFullName("Người dùng");
    f.setPassword("Password1234");
    f.setRole(Role.TENANT);
    auth.register(f);
    assertThat(accounts.findByEmailIgnoreCase(email).orElseThrow().getEmail())
        .isEqualTo(email.toLowerCase(Locale.ROOT));
    assertThatThrownBy(() -> auth.register(f)).isInstanceOf(BusinessException.class);
    f.setEmail(UUID.randomUUID() + "@test.invalid");
    f.setRole(Role.ADMIN);
    assertThatThrownBy(() -> auth.register(f)).isInstanceOf(BusinessException.class);
  }

  @Test
  void csrfAndRoleBoundaries() throws Exception {
    mvc.perform(get("/")).andExpect(status().isOk());
    mvc.perform(get("/rooms")).andExpect(status().isOk());
    mvc.perform(get("/admin")).andExpect(status().is3xxRedirection());
    mvc.perform(get("/admin").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isForbidden());
    mvc.perform(post("/tenant/favorites/" + roomId).with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isForbidden());
    mvc.perform(post("/vnpay/ipn").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/vnpay/ipn").param("vnp_TxnRef", "fake-reference"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("97")));
    mvc.perform(
            post("/tenant/favorites/" + roomId)
                .with(user(tenant.getEmail()).roles("TENANT"))
                .with(csrf()))
        .andExpect(status().is3xxRedirection());
  }

  @Test
  void chatRoomCandidatesExcludeHiddenBlockedAndReserved() {
    assertThat(query.search(null, null, null, null, null, null, null, null, null, "newest", 0)
            .getContent().stream().map(v -> v.id()))
        .contains(roomId);
    listingService.action(roomId, owner.getId(), "hide");
    assertThat(query.search(null, null, null, null, null, null, null, null, null, "newest", 0)
            .getContent().stream().map(v -> v.id()))
        .doesNotContain(roomId);
    listingService.action(roomId, owner.getId(), "show");
    var version = listings.findByRoomId(roomId).orElseThrow().getVersion();
    listingService.moderate(roomId, admin.getId(), "block", "Vi phạm", version);
    assertThat(query.search(null, null, null, null, null, null, null, null, null, "newest", 0)
            .getContent().stream().map(v -> v.id()))
        .doesNotContain(roomId);
  }

  @Test
  void wrongOwnerAndTenantCannotMutate() {
    Long q = send(tenant);
    assertThatThrownBy(() -> rentals.decide(q, otherOwner.getId(), true, ""))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> rentals.cancel(q, otherTenant.getId()))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> listingService.action(roomId, otherOwner.getId(), "hide"))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void rentalLifecycleAndSnapshots() {
    Long q = send(tenant);
    assertThatThrownBy(() -> send(tenant)).isInstanceOf(BusinessException.class);
    Long q2 = send(otherTenant);
    rentals.decide(q, owner.getId(), true, "");
    assertThat(rooms.findById(roomId).orElseThrow().getStatus()).isEqualTo(RoomStatus.RESERVED);
    assertThat(requests.findById(q2).orElseThrow().getStatus()).isEqualTo(RequestStatus.REJECTED);
    var t = tenancies.findByRequestId(q).orElseThrow();
    var rf = new Forms.ReviewForm();
    rf.setComment("Rất phù hợp");
    assertThatThrownBy(() -> tenants.review(t.getId(), tenant.getId(), rf))
        .isInstanceOf(BusinessException.class);
    rentals.tenancy(t.getId(), owner.getId(), "receive", RentalService.today(), "", false);
    tenants.review(t.getId(), tenant.getId(), rf);
    tenants.review(t.getId(), tenant.getId(), rf);
    assertThat(reviews.findByTenancyId(t.getId())).isPresent();
    rentals.tenancy(
        t.getId(), owner.getId(), "end", RentalService.today(), "Kết thúc theo thỏa thuận", false);
    assertThat(rooms.findById(roomId).orElseThrow().getStatus()).isEqualTo(RoomStatus.AVAILABLE);
    assertThat(listings.findByRoomId(roomId).orElseThrow().isVisible()).isFalse();
    assertThat(tenancies.findById(t.getId()).orElseThrow().getMonthlyRentSnapshot())
        .isEqualByComparingTo("2500000");
  }

  @Test
  void editCancelsPendingAndReentersModeration() {
    Long q = send(tenant);
    var f = query.edit(roomId, owner.getId());
    f.setTitle("Tiêu đề cập nhật");
    listingService.save(owner.getId(), f, List.of());
    assertThat(requests.findById(q).orElseThrow().getStatus()).isEqualTo(RequestStatus.CANCELLED);
    assertThat(listings.findByRoomId(roomId).orElseThrow().getModerationStatus())
        .isEqualTo(ListingStatus.PENDING_REVIEW);
    assertThatThrownBy(() -> query.detail(roomId, null)).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> listingService.save(owner.getId(), f, List.of()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void simultaneousAcceptHasExactlyOneWinner() throws Exception {
    assertSingleApproval();
  }

  private void assertSingleApproval() throws Exception {
    Long first = send(tenant), second = send(otherTenant);
    var gate = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Boolean>> result = new ArrayList<>();
      for (Long id : List.of(first, second))
        result.add(
            pool.submit(
                () -> {
                  gate.await();
                  try {
                    rentals.decide(id, owner.getId(), true, "");
                    return true;
                  } catch (BusinessException e) {
                    return false;
                  }
                }));
      gate.countDown();
      int wins = 0;
      for (var future : result) if (future.get(15, TimeUnit.SECONDS)) wins++;
      assertThat(wins).isEqualTo(1);
      assertThat(rentals.tenancies(owner.getId(), true)).hasSize(1);
      assertThat(rooms.findById(roomId).orElseThrow().getStatus()).isEqualTo(RoomStatus.RESERVED);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void favoriteIsIdempotentAndHiddenContentDoesNotLeak() throws Exception {
    tenants.favorite(roomId, tenant.getId(), true);
    tenants.favorite(roomId, tenant.getId(), true);
    assertThat(tenants.favorites(tenant.getId())).hasSize(1);
    listingService.action(roomId, owner.getId(), "hide");
    assertThat(tenants.favorites(tenant.getId()).get(0).get("room")).isNull();
    mvc.perform(get("/rooms/" + roomId)).andExpect(status().isNotFound());
    Long image = images.findByRoomIdOrderBySortOrderAsc(roomId).get(0).getId();
    mvc.perform(get("/images/" + image)).andExpect(status().isNotFound());
    mvc.perform(get("/tenant/favorites").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk());
  }

  @Test
  void resetTokenIsSingleUseAndExpiredTokenFails() {
    String[] reset = tx.execute(s -> auth.createReset(tenant.getEmail()));
    assertThat(reset).isNotNull();
    assertThat(
            tokens.findAll().stream()
                .anyMatch(t -> t.getTokenHash().equals(AuthService.hash(reset[1]))))
        .isTrue();
    auth.reset(reset[1], "NewPassword123");
    assertThat(
            encoder.matches(
                "NewPassword123",
                accounts.findById(tenant.getId()).orElseThrow().getPasswordHash()))
        .isTrue();
    assertThatThrownBy(() -> auth.reset(reset[1], "AnotherPassword123"))
        .isInstanceOf(BusinessException.class);
    String[] expired = tx.execute(s -> auth.createReset(tenant.getEmail()));
    tx.executeWithoutResult(
        s ->
            tokens
                .findByTokenHash(AuthService.hash(expired[1]))
                .orElseThrow()
                .setExpiresAt(Instant.now().minusSeconds(1)));
    assertThatThrownBy(() -> auth.reset(expired[1], "AnotherPassword123"))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void bannedPrincipalIsRemovedAndPendingRequestCancelled() throws Exception {
    Long q = send(tenant);
    adminService.accountStatus(tenant.getId(), admin.getId(), true);
    assertThat(requests.findById(q).orElseThrow().getStatus()).isEqualTo(RequestStatus.CANCELLED);
    mvc.perform(get("/tenant/requests").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().is3xxRedirection());
    assertThatThrownBy(() -> adminService.accountStatus(admin.getId(), admin.getId(), true))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void reviewHiddenByAdminDoesNotReappearOnEdit() {
    Long q = send(tenant);
    rentals.decide(q, owner.getId(), true, "");
    var t = tenancies.findByRequestId(q).orElseThrow();
    rentals.tenancy(t.getId(), owner.getId(), "receive", RentalService.today(), "", false);
    var f = new Forms.ReviewForm();
    f.setComment("Nhận xét");
    tenants.review(t.getId(), tenant.getId(), f);
    var r = reviews.findByTenancyId(t.getId()).orElseThrow();
    tenants.moderateReview(r.getId(), admin.getId(), true, "Cần kiểm tra nội dung");
    f.setComment("Đã cập nhật");
    tenants.review(t.getId(), tenant.getId(), f);
    assertThat(reviews.findById(r.getId()).orElseThrow().getStatus())
        .isEqualTo(ReviewStatus.HIDDEN);
    tenants.deleteReview(t.getId(), tenant.getId());
    assertThatThrownBy(() -> tenants.review(t.getId(), tenant.getId(), f))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void invalidUploadAndFilterRejected() {
    var f = query.edit(roomId, owner.getId());
    assertThatThrownBy(
            () ->
                listingService.save(
                    owner.getId(),
                    f,
                    List.of(
                        new MockMultipartFile(
                            "files", "fake.png", "image/png", "not an image".getBytes()))))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(
            () ->
                query.search(
                    null,
                    null,
                    null,
                    new BigDecimal(100),
                    new BigDecimal(1),
                    null,
                    null,
                    null,
                    null,
                    "newest",
                    0))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(
            () ->
                query.search(
                    null, null, null, null, null, null, null, null, null, "passwordHash", 0))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void geospatialDistanceAndRadiusBoundaryAreInclusive() {
    var room = rooms.findById(roomId).orElseThrow();
    room.setLatitude(BigDecimal.ZERO);
    room.setLongitude(new BigDecimal("0.01"));
    rooms.save(room);
    var distance = RoomQueryService.distanceKm(
        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.01"));
    Long nearerRoom = addVisibleRoom(room, 1);
    Long withoutCoords = addVisibleRoom(room, 0);
    var missingCoordinates = rooms.findById(withoutCoords).orElseThrow();
    missingCoordinates.setLatitude(null);
    missingCoordinates.setLongitude(null);
    rooms.save(missingCoordinates);
    assertThat(distance).isBetween(new BigDecimal("1.11"), new BigDecimal("1.12"));
    var nearestResults = geoSearch(distance, null, null, null, "nearest", 0).getContent();
    assertThat(nearestResults).extracting(v -> v.id()).contains(roomId).doesNotContain(withoutCoords);
    assertThat(nearestResults.getFirst().id()).isEqualTo(nearerRoom);
    assertThat(geoSearch(distance.subtract(new BigDecimal("0.000001")), null, null, null, "nearest", 0)
        .getContent()).extracting(v -> v.id()).doesNotContain(roomId);
    assertThatThrownBy(() -> query.search(null, null, null, null, null, null, null, null, null,
        "nearest", 0, new BigDecimal("90.000001"), BigDecimal.ZERO, BigDecimal.ONE, "Đã chọn", true))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> geoSearch(new BigDecimal("201"), null, null, null, "nearest", 0))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void geospatialSearchCombinesFiltersAndPaginatesAfterRadiusFiltering() {
    var base = rooms.findById(roomId).orElseThrow();
    base.setLatitude(BigDecimal.ZERO);
    base.setLongitude(BigDecimal.ZERO);
    rooms.save(base);
    for (int i = 0; i < 13; i++) addVisibleRoom(base, i);
    var first = geoSearch(new BigDecimal("1"), new BigDecimal("3000000"), "Hà Nội",
        base.getCategory().getId(), "nearest", 0);
    var second = geoSearch(new BigDecimal("1"), new BigDecimal("3000000"), "Hà Nội",
        base.getCategory().getId(), "nearest", 1);
    assertThat(first.getTotalElements()).isEqualTo(13);
    assertThat(first.getContent()).hasSize(12);
    assertThat(second.getContent()).hasSize(1);
    assertThat(first.getContent()).allMatch(v -> v.monthlyRent().compareTo(new BigDecimal("3000000")) >= 0);
    assertThat(first.getContent()).extracting(v -> v.id()).doesNotContain(roomId);
    assertThat(first.getContent()).extracting(v -> v.id())
        .doesNotContainAnyElementsOf(second.getContent().stream().map(v -> v.id()).toList());
    assertThat(geoSearch(new BigDecimal("1"), new BigDecimal("3000000"), "Phú Thọ",
        base.getCategory().getId(), "nearest", 0).getTotalElements()).isZero();
  }

  @Test
  void renewalUsesTemplateAndActivatesRentAndDepositOnlyAfterBothSign() throws Exception {
    var booked = reserved();
    Long id = tenancies.findByRoomLandlordIdOrderByCreatedAtDesc(owner.getId()).getFirst().getId();
    deposits.cash(booked.getId(), owner.getId());
    LocalDate today = RentalService.today();
    LocalDate lastTerm = YearMonth.from(today).minusMonths(1).atEndOfMonth();
    var first = contractService.createDraft(id, owner.getId(), today.plusMonths(1)).current();
    assertThat(first.content()).contains("CỘNG HÒA XÃ HỘI", "TRÁCH NHIỆM CHUNG", "Tiền điện");
    contractService.sign(id, owner.getId(), Role.LANDLORD, contractSignature("DemoPassword123", first));
    contractService.sign(id, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", first));
    assertThat(tenancies.findById(id).orElseThrow().getContractEndDate()).isEqualTo(today.plusMonths(1));

    // Simulate an existing term that expired before the current billing month.
    tx.executeWithoutResult(status -> {
      var t = tenancies.findById(id).orElseThrow();
      t.setActualStartDate(lastTerm.minusMonths(2));
      t.setContractEndDate(lastTerm);
    });
    var nextEnd = today.plusMonths(6);
    contractService.requestRenewal(id, tenant.getId(), nextEnd);
    var request = contractService.view(id, owner.getId(), Role.LANDLORD).renewals().getFirst();
    mvc.perform(get("/landlord/tenancies/" + id + "/contract").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Tạo phụ lục gia hạn")));
    contractService.decideRenewal(id, owner.getId(), request.id(), true,
        new BigDecimal("2900000"), new BigDecimal("1500000"), null);
    var addendum = contractService.view(id, owner.getId(), Role.LANDLORD).current();
    assertThat(addendum.content()).contains("PHỤ LỤC GIA HẠN", nextEnd.toString());
    var period = YearMonth.from(today);
    var bill = billing.createDraft(id, owner.getId(), billingDraft(period, "0", "0", "0", "0", 1));
    contractService.sign(id, owner.getId(), Role.LANDLORD, contractSignature("DemoPassword123", addendum));
    assertThat(tenancies.findById(id).orElseThrow().getContractEndDate()).isEqualTo(lastTerm);
    assertThat(billing.view(bill, owner.getId(), Role.LANDLORD).rentAmount()).isEqualByComparingTo("2500000");
    contractService.sign(id, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", addendum));
    billing.issue(bill, owner.getId());
    assertThat(tenancies.findById(id).orElseThrow().getContractEndDate()).isEqualTo(nextEnd);
    assertThat(billing.view(bill, owner.getId(), Role.LANDLORD).rentAmount()).isEqualByComparingTo("2900000");
    var currentDeposit = deposit(booked.getId());
    deposits.confirmTopUp(booked.getId(), owner.getId(), currentDeposit.getVersion(),
        new BigDecimal("300000"), "Đã nhận bổ sung");
    assertThat(deposit(booked.getId()).balance()).isEqualByComparingTo("1500000");
    mvc.perform(get("/tenant/tenancies").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString(nextEnd.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")))));
  }

  @Test
  void billingCarriesElectricityAndSeparatesAdvanceAndClosingPeriods() throws Exception {
    tx.executeWithoutResult(status -> listings.findByRoomId(roomId).orElseThrow()
        .setElectricityUnitPrice(new BigDecimal("3500")));
    Long id = activeTenancy(roomId, tenant);
    var period = YearMonth.from(RentalService.today());
    tx.executeWithoutResult(status -> tenancies.findById(id).orElseThrow()
        .setActualStartDate(period.minusMonths(1).atDay(1)));
    var previous = billingDraft(period.minusMonths(1), "12", "12", "4", "4", 1);
    previous.setAdvanceBilling(true);
    billing.issue(billing.createDraft(id, owner.getId(), previous), owner.getId());

    mvc.perform(get("/landlord/billing/reading-suggestion")
            .param("tenancyId", id.toString()).param("period", period.toString())
            .with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.electricityStart").value(12))
        .andExpect(jsonPath("$.advanceBilling").value(true));

    var current = billingDraft(period, "0", "20", "4", "7", 1);
    current.setElectricityStart(null);
    current.setAdvanceBilling(true);
    current.setRequestedDueDate(period.atDay(12));
    Long bill = billing.createDraft(id, owner.getId(), current);
    billing.issue(bill, owner.getId());
    var statement = billing.view(bill, owner.getId(), Role.LANDLORD);
    assertThat(statement.meterPeriod()).isEqualTo(period.minusMonths(1).toString());
    assertThat(statement.electricityStart()).isEqualByComparingTo("12");
    assertThat(statement.dueDate()).isEqualTo(period.atDay(12));

    rentals.tenancy(id, owner.getId(), "end", RentalService.today(), "Trả phòng", false);
    mvc.perform(get("/landlord/billing").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Điện nước khi trả phòng")));
    var closing = billingDraft(period, "0", "22", "7", "8", 1);
    closing.setElectricityStart(null);
    Long finalBill = billing.createClosingDraft(id, owner.getId(), closing);
    mvc.perform(get("/landlord/billing/" + finalBill).with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    billing.issue(finalBill, owner.getId());
    var finalStatement = billing.view(finalBill, owner.getId(), Role.LANDLORD);
    assertThat(finalStatement.meterPeriod()).isEqualTo(period.toString());
    assertThat(finalStatement.electricityStart()).isEqualByComparingTo("20");
    assertThat(finalStatement.electricityAmount()).isEqualByComparingTo("7000");
    assertThat(finalStatement.rentAmount()).isZero();
    assertThat(finalStatement.serviceFeeAmount()).isZero();
    assertThat(billing.closingTenancies(owner.getId())).isEmpty();
  }

  @Test
  void switchingToAdvanceBillingDoesNotChargeTheSameMeterPeriodTwice() {
    Long id = activeTenancy(roomId, tenant);
    var current = YearMonth.from(RentalService.today());
    tx.executeWithoutResult(status -> {
      tenancies.findById(id).orElseThrow().setActualStartDate(current.minusMonths(1).atDay(1));
      listings.findByRoomId(roomId).orElseThrow().setElectricityUnitPrice(new BigDecimal("3500"));
    });
    var previous = billingDraft(current.minusMonths(1), "10", "12", "2", "4", 1);
    billing.issue(billing.createDraft(id, owner.getId(), previous), owner.getId());
    var firstAdvance = billingDraft(current, "12", "14", "4", "6", 1);
    firstAdvance.setAdvanceBilling(true);
    Long statementId = billing.createDraft(id, owner.getId(), firstAdvance);
    billing.issue(statementId, owner.getId());
    var statement = billing.view(statementId, owner.getId(), Role.LANDLORD);
    assertThat(statement.utilitiesAlreadyBilled()).isTrue();
    assertThat(statement.electricityAmount()).isZero();
    assertThat(statement.waterAmount()).isZero();
    assertThat(statement.rentAmount()).isEqualByComparingTo("2500000");
    assertThat(statement.dueDate()).isEqualTo(current.atDay(5));
  }

  @Test
  void refundQrReservesBalanceAndRequiresTheTenantToConfirm() throws Exception {
    var booked = reserved();
    Long id = tenancies.findByRoomLandlordIdOrderByCreatedAtDesc(owner.getId()).getFirst().getId();
    deposits.cash(booked.getId(), owner.getId());
    var contract = contractService.createDraft(id, owner.getId()).current();
    contractService.sign(id, owner.getId(), Role.LANDLORD, contractSignature("DemoPassword123", contract));
    contractService.sign(id, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", contract));
    rentals.tenancy(id, owner.getId(), "end", RentalService.today(), "Trả phòng", false);
    var bank = payouts.register(tenant.getId(), Role.TENANT, "BIDV", "25001303030", "NGUYEN VAN A", "DemoPassword123");
    var landlordDeposits = get("/landlord/deposits").with(user(owner.getEmail()).roles("LANDLORD"));
    mvc.perform(landlordDeposits).andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("chờ quản trị viên duyệt")))
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(bank.getAccountNumber()))));
    payouts.review(admin.getId(), bank.getId(), true, "Đã xác minh");
    mvc.perform(landlordDeposits).andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString(bank.getAccountNumber())))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Tạo phiếu và xem mã VietQR")));
    mvc.perform(get("/landlord/deposits").with(user(otherOwner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(bank.getAccountNumber()))));
    mvc.perform(get("/tenant/transfers").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Tài khoản nhận hoàn cọc")));
    var refund = deposits.openRefund(booked.getId(), owner.getId(), new BigDecimal("1100000"));
    mvc.perform(get("/landlord/deposits/refunds/" + refund).with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString(bank.getAccountNumber())));
    mvc.perform(get("/landlord/deposits/refunds/" + refund + "/qr.png").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk()).andExpect(content().contentType("image/png"));
    assertThatThrownBy(() -> deposits.openRefund(booked.getId(), owner.getId(), BigDecimal.ONE))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> deposits.settle(booked.getId(), owner.getId(), deposit(booked.getId()).getVersion(),
        "REFUND", new BigDecimal("100001"), "Hoàn ngoài phiếu")).isInstanceOf(BusinessException.class);
    deposits.completeRefundStep(refund, owner.getId(), Role.LANDLORD, "report", "BANK123");
    assertThat(deposit(booked.getId()).getRefunded()).isZero();
    assertThatThrownBy(() -> deposits.completeRefundStep(refund, otherTenant.getId(), Role.TENANT, "receive", null))
        .isInstanceOf(BusinessException.class);
    deposits.completeRefundStep(refund, tenant.getId(), Role.TENANT, "dispute", "Chưa thấy tiền vào");
    deposits.completeRefundStep(refund, owner.getId(), Role.LANDLORD, "report", "BANK123");
    deposits.completeRefundStep(refund, tenant.getId(), Role.TENANT, "receive", null);
    assertThat(deposit(booked.getId()).balance()).isEqualByComparingTo("100000");
    assertThat(deposits.refund(refund, tenant.getId(), Role.TENANT).state()).isEqualTo("RECEIVED");
    assertThatThrownBy(() -> deposits.completeRefundStep(refund, tenant.getId(), Role.TENANT, "receive", null))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void contractNeedsBothPartiesReauthenticationAndPreventsDuplicateSigning() {
    Long tenancyId = acceptedContractTenancy();
    var draft = contractService.createDraft(tenancyId, owner.getId());
    assertThat(draft.current().number()).isEqualTo(1);
    assertThat(draft.current().content()).contains("2500000", "BÊN CHO THUÊ", "BÊN THUÊ");
    assertThatThrownBy(() -> contractService.view(tenancyId, otherTenant.getId(), Role.TENANT))
        .isInstanceOf(BusinessException.class);

    var wrongPassword = contractSignature("WrongPassword123", draft.current());
    assertThatThrownBy(() -> contractService.sign(tenancyId, owner.getId(), Role.LANDLORD, wrongPassword))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> contractService.sign(
        tenancyId, otherTenant.getId(), Role.TENANT, contractSignature("DemoPassword123", draft.current())))
        .isInstanceOf(BusinessException.class);

    contractService.sign(tenancyId, owner.getId(), Role.LANDLORD, contractSignature("DemoPassword123", draft.current()));
    var afterOwner = contractService.view(tenancyId, tenant.getId(), Role.TENANT);
    assertThat(afterOwner.current().fullySigned()).isFalse();
    assertThat(afterOwner.current().signatures()).extracting(s -> s.role()).containsExactly("LANDLORD");
    contractService.sign(tenancyId, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", afterOwner.current()));
    var complete = contractService.view(tenancyId, tenant.getId(), Role.TENANT);
    assertThat(complete.current().fullySigned()).isTrue();
    assertThat(complete.current().signatures()).extracting(s -> s.role())
        .containsExactlyInAnyOrder("LANDLORD", "TENANT");
    assertThatThrownBy(() -> contractService.sign(
        tenancyId, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", complete.current())))
        .isInstanceOf(BusinessException.class);

    var file = contractService.download(tenancyId, 1, owner.getId(), Role.LANDLORD);
    assertThat(pdfText(file.content()))
        .contains(complete.current().contentSha256(), "xác nhận trong ứng dụng", "LANDLORD", "TENANT");
    assertThatThrownBy(() -> contractService.download(tenancyId, 1, otherTenant.getId(), Role.TENANT))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void contractRevisionKeepsSignedVersionAndRequiresNewSignatures() {
    Long tenancyId = acceptedContractTenancy();
    var first = contractService.createDraft(tenancyId, owner.getId()).current();
    contractService.sign(tenancyId, owner.getId(), Role.LANDLORD, contractSignature("DemoPassword123", first));
    contractService.sign(tenancyId, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", first));

    String revisedText = first.content() + "\nĐiều khoản bổ sung đã được hai bên rà soát.";
    var afterEdit = contractService.createRevision(tenancyId, owner.getId(), revisedText);
    assertThat(afterEdit.current().number()).isEqualTo(2);
    assertThat(afterEdit.current().content()).isEqualTo(revisedText);
    assertThat(afterEdit.current().contentSha256()).isNotEqualTo(first.contentSha256());
    assertThat(afterEdit.current().signatures()).isEmpty();
    var archived = afterEdit.history().stream().filter(v -> v.number() == 1).findFirst().orElseThrow();
    assertThat(archived.content()).isEqualTo(first.content());
    assertThat(archived.contentSha256()).isEqualTo(first.contentSha256());
    assertThat(archived.fullySigned()).isTrue();
    assertThatThrownBy(() -> contractService.sign(
        tenancyId, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", first)))
        .isInstanceOf(BusinessException.class);
    assertThat(contractService.download(tenancyId, 1, tenant.getId(), Role.TENANT).filename())
        .contains("-v1.pdf");
  }

  @Test
  void legacyTenanciesRemainUnchangedUntilOwnerExplicitlyStartsContract() {
    Long tenancyId = acceptedContractTenancy();
    var oldRecord = contractService.view(tenancyId, owner.getId(), Role.LANDLORD);
    assertThat(oldRecord.current()).isNull();
    assertThat(oldRecord.eligible()).isTrue();

    var tenancy = tenancies.findById(tenancyId).orElseThrow();
    rentals.tenancy(tenancyId, owner.getId(), "receive", RentalService.today(), "", false);
    assertThat(tenancies.findById(tenancyId).orElseThrow().getStatus()).isEqualTo(TenancyStatus.ACTIVE);
    var explicitDraft = contractService.createDraft(tenancyId, owner.getId());
    assertThat(explicitDraft.current().content()).contains(tenancy.getRoomAddressSnapshot());
  }

  @Test
  void completedLegacyTenancyCannotBeSilentlyConvertedToContract() {
    Long tenancyId = acceptedContractTenancy();
    rentals.tenancy(tenancyId, owner.getId(), "receive", RentalService.today(), "", false);
    rentals.tenancy(tenancyId, owner.getId(), "end", RentalService.today(), "Hết hạn thuê", false);
    assertThat(contractService.view(tenancyId, owner.getId(), Role.LANDLORD).current()).isNull();
    assertThatThrownBy(() -> contractService.createDraft(tenancyId, owner.getId()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void contractPagesRenderForBothParticipants() throws Exception {
    Long tenancyId = acceptedContractTenancy();
    mvc.perform(get("/landlord/tenancies/" + tenancyId + "/contract")
            .with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    mvc.perform(get("/tenant/tenancies/" + tenancyId + "/contract")
            .with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk());
  }

  @Test
  void monthlyBillingCalculatesPerM3AndKeepsIssuedPricesAndAmounts() {
    Long tenancyId = activeTenancy(roomId, tenant);
    var listing = listings.findByRoomId(roomId).orElseThrow();
    listing.setElectricityUnitPrice(new BigDecimal("3000"));
    listing.setWaterUnitPrice(new BigDecimal("15000"));
    listing.setServiceFee(new BigDecimal("120000"));
    listing.setWaterBillingMethod(WaterBillingMethod.PER_M3);
    listings.save(listing);

    Long statementId = billing.createDraft(
        tenancyId, owner.getId(), billingDraft(YearMonth.from(RentalService.today()),
            "10", "18", "2", "5.5", 1));
    var draft = billing.view(statementId, owner.getId(), Role.LANDLORD);
    assertThat(draft.status()).isEqualTo("DRAFT");
    assertThat(draft.electricityAmount()).isEqualByComparingTo("24000.00");
    assertThat(draft.waterAmount()).isEqualByComparingTo("52500.00");
    assertThat(draft.totalAmount()).isEqualByComparingTo("2696500.00");
    assertThatThrownBy(() -> billing.view(statementId, tenant.getId(), Role.TENANT))
        .isInstanceOf(BusinessException.class);

    billing.issue(statementId, owner.getId());
    var issued = billing.view(statementId, owner.getId(), Role.LANDLORD);
    assertThat(issued.status()).isEqualTo("UNPAID");
    assertThat(issued.rentUnitPrice()).isEqualByComparingTo("2500000.00");
    assertThat(issued.electricityUnitPrice()).isEqualByComparingTo("3000.00");
    assertThat(issued.serviceFeeUnitPrice()).isEqualByComparingTo("120000.00");
    assertThat(issued.totalAmount()).isEqualByComparingTo("2696500.00");

    var changedListing = listings.findByRoomId(roomId).orElseThrow();
    changedListing.setElectricityUnitPrice(new BigDecimal("99000"));
    changedListing.setWaterUnitPrice(new BigDecimal("88000"));
    changedListing.setServiceFee(new BigDecimal("500000"));
    listings.save(changedListing);
    var afterPriceChange = billing.view(statementId, owner.getId(), Role.LANDLORD);
    assertThat(afterPriceChange.electricityUnitPrice()).isEqualByComparingTo("3000.00");
    assertThat(afterPriceChange.waterUnitPrice()).isEqualByComparingTo("15000.00");
    assertThat(afterPriceChange.rentUnitPrice()).isEqualByComparingTo("2500000.00");
    assertThat(afterPriceChange.serviceFeeUnitPrice()).isEqualByComparingTo("120000.00");
    assertThat(afterPriceChange.serviceFeeAmount()).isEqualByComparingTo("120000.00");
    assertThat(afterPriceChange.totalAmount()).isEqualByComparingTo("2696500.00");
  }

  @Test
  void monthlyBillingUsesPeopleCountForPerPersonWater() {
    Long tenancyId = activeTenancy(roomId, tenant);
    var listing = listings.findByRoomId(roomId).orElseThrow();
    listing.setElectricityUnitPrice(new BigDecimal("2500"));
    listing.setWaterUnitPrice(new BigDecimal("23000"));
    listing.setServiceFee(BigDecimal.ZERO);
    listing.setWaterBillingMethod(WaterBillingMethod.PER_PERSON);
    listings.save(listing);

    Long statementId = billing.createDraft(
        tenancyId, owner.getId(), billingDraft(YearMonth.from(RentalService.today()),
            "1", "5", "4", "9", 2));
    var draft = billing.view(statementId, owner.getId(), Role.LANDLORD);
    assertThat(draft.waterUsage()).isEqualByComparingTo("5");
    assertThat(draft.waterAmount()).isEqualByComparingTo("46000.00");
    billing.issue(statementId, owner.getId());
    assertThat(billing.view(statementId, owner.getId(), Role.LANDLORD).waterAmount())
        .isEqualByComparingTo("46000.00");
  }

  @Test
  void billingRejectsDuplicateCyclesInvalidReadingsAndNonOwners() {
    Long tenancyId = activeTenancy(roomId, tenant);
    var period = YearMonth.from(RentalService.today());
    var valid = billingDraft(period, "10", "12", "1", "2", 1);
    assertThatThrownBy(() -> billing.createDraft(tenancyId, otherOwner.getId(), valid))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> billing.createDraft(tenancyId, tenant.getId(), valid))
        .isInstanceOf(BusinessException.class);

    var badElectricity = billingDraft(period, "12", "11", "1", "2", 1);
    assertThatThrownBy(() -> billing.createDraft(tenancyId, owner.getId(), badElectricity))
        .isInstanceOf(BusinessException.class);
    var badWater = billingDraft(period, "10", "12", "2", "1", 1);
    assertThatThrownBy(() -> billing.createDraft(tenancyId, owner.getId(), badWater))
        .isInstanceOf(BusinessException.class);

    Long statementId = billing.createDraft(tenancyId, owner.getId(), valid);
    assertThatThrownBy(() -> billing.createDraft(tenancyId, owner.getId(), valid))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> billing.updateDraft(statementId, otherOwner.getId(), valid))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> billing.issue(statementId, otherOwner.getId()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void billingTracksOverdueCashReceiptAndBlocksSecondConfirmation() {
    Long tenancyId = activeTenancy(roomId, tenant);
    var tenancy = tenancies.findById(tenancyId).orElseThrow();
    YearMonth current = YearMonth.from(RentalService.today());
    YearMonth period = current.minusMonths(3);
    tenancy.setActualStartDate(period.minusMonths(1).atDay(1));
    tenancies.save(tenancy);
    Long statementId = billing.createDraft(
        tenancyId, owner.getId(), billingDraft(period, "0", "0", "0", "0", 1));
    billing.issue(statementId, owner.getId());
    var overdue = billing.view(statementId, owner.getId(), Role.LANDLORD);
    assertThat(overdue.status()).isEqualTo("OVERDUE");
    assertThat(billing.ownerStatements(owner.getId(), roomId, period.toString(), "OVERDUE"))
        .hasSize(1);
    assertThat(billing.ownerStatements(owner.getId(), roomId, period.toString(), "UNPAID"))
        .isEmpty();
    assertThatThrownBy(() -> billing.ownerStatements(
        otherOwner.getId(), roomId, period.toString(), "OVERDUE"))
        .isInstanceOf(BusinessException.class);
    assertThat(billing.tenantStatements(tenant.getId())).hasSize(1);
    assertThatThrownBy(() -> billing.view(statementId, otherTenant.getId(), Role.TENANT))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> billing.confirmCashPayment(
        statementId, otherOwner.getId(), LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")),
        overdue.totalAmount()))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> billing.confirmCashPayment(
        statementId, owner.getId(), LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")),
        overdue.totalAmount().subtract(BigDecimal.ONE)))
        .isInstanceOf(BusinessException.class);

    LocalDateTime receivedAt = overdue.issuedAt().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDateTime();
    billing.confirmCashPayment(statementId, owner.getId(), receivedAt, overdue.totalAmount());
    var paid = billing.view(statementId, owner.getId(), Role.LANDLORD);
    assertThat(paid.status()).isEqualTo("PAID");
    assertThat(paid.paidAmount()).isEqualByComparingTo(overdue.totalAmount());
    assertThat(paid.receivedBy()).isEqualTo(owner.getFullName());
    assertThat(paid.paidAt()).isNotNull();
    assertThat(billing.tenantStatements(tenant.getId()).get(0).status()).isEqualTo("PAID");
    assertThat(billing.ownerStatements(owner.getId(), roomId, period.toString(), "PAID"))
        .hasSize(1);
    assertThat(billing.ownerStatements(owner.getId(), roomId, period.toString(), "OVERDUE"))
        .isEmpty();
    assertThatThrownBy(() -> billing.confirmCashPayment(
        statementId, owner.getId(), receivedAt.plusMinutes(1), overdue.totalAmount()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void billingPagesRenderForBothParticipants() throws Exception {
    Long tenancyId = activeTenancy(roomId, tenant);
    Long statementId = billing.createDraft(
        tenancyId, owner.getId(), billingDraft(YearMonth.from(RentalService.today()),
            "0", "4", "0", "2", 1));
    billing.issue(statementId, owner.getId());
    var statement = billingStatements.findById(statementId).orElseThrow();
    LocalDate dueDate = statement.getDueDate();
    paymentReminderJob.runForDate(dueDate.minusDays(3));
    mvc.perform(get("/landlord/billing").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    mvc.perform(get("/landlord/billing")
            .param("roomId", roomId.toString())
            .param("period", YearMonth.from(statement.getPeriodStart()).toString())
            .param("status", "UNPAID")
            .with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    mvc.perform(get("/tenant/billing").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk());
    mvc.perform(get("/tenant/notifications").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("sắp đến hạn")));
    assertThat(paymentReminders.findByTenantIdOrderByCreatedAtDesc(tenant.getId())).hasSize(1);
    assertThat(paymentReminders.findByTenantIdOrderByCreatedAtDesc(otherTenant.getId())).isEmpty();
    mvc.perform(get("/tenant/notifications").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/landlord/billing")
            .param("roomId", roomId.toString())
            .with(user(otherOwner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/landlord/billing/" + statementId)
            .with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    mvc.perform(get("/tenant/billing/" + statementId)
            .with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk());
  }

  @Test
  void vnpayCheckoutUsesTheDatabaseAmountAndStoresUniqueReference() throws Exception {
    Long statementId = issuedStatement(tenant, YearMonth.from(RentalService.today()));
    var statement = billingStatements.findById(statementId).orElseThrow();

    var checkoutResponse = mvc.perform(post("/tenant/billing/" + statementId + "/vnpay")
            .param("amount", "1")
            .with(user(tenant.getEmail()).roles("TENANT"))
            .with(csrf()))
        .andExpect(status().is3xxRedirection())
        .andReturn();
    String checkout = checkoutResponse.getResponse().getRedirectedUrl();
    var attempt = vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(statementId).getFirst();

    assertThat(checkout).startsWith("https://sandbox.vnpayment.vn/paymentv2/vpcpay.html?");
    assertThat(queryParameter(checkout, "vnp_Amount"))
        .isEqualTo(statement.getTotalAmount().movePointRight(2).toBigIntegerExact().toString());
    assertThat(queryParameter(checkout, "vnp_TxnRef")).isEqualTo(attempt.getReference());
    assertThat(VnPaySignature.verify(
        queryParameters(checkout), "test-only-vnpay-secret-do-not-use-in-production"))
        .isTrue();
    assertThat(attempt.getAmount()).isEqualByComparingTo(statement.getTotalAmount());
    assertThat(attempt.getStatus()).isEqualTo(VnPayAttemptStatus.PENDING);
    assertThatThrownBy(() -> vnpayPayments.startPayment(statementId, tenant.getId(), "127.0.0.1"))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> vnpayPayments.startPayment(statementId, otherTenant.getId(), "127.0.0.1"))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void vnpayRejectsBadSignatureAndAmountWithoutChangingInvoiceOrAttempt() {
    Long statementId = issuedStatement(tenant, YearMonth.from(RentalService.today()));
    vnpayPayments.startPayment(statementId, tenant.getId(), "127.0.0.1");
    var attempt = vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(statementId).getFirst();
    var badSignature = signedVnPayIpn(attempt, "00", "00", "710001");
    badSignature.set("vnp_Amount", "1");

    assertThat(vnpayPayments.handleIpn(badSignature).code()).isEqualTo("97");
    var badAmount = signedVnPayIpn(attempt, "00", "00", "710002");
    badAmount.set("vnp_Amount", "1");
    badAmount.set("vnp_SecureHash", signVnPayIpn(badAmount));
    assertThat(vnpayPayments.handleIpn(badAmount).code()).isEqualTo("04");
    var badMerchant = signedVnPayIpn(attempt, "00", "00", "710006");
    badMerchant.set("vnp_TmnCode", "WRONGCODE");
    badMerchant.set("vnp_SecureHash", signVnPayIpn(badMerchant));
    assertThat(vnpayPayments.handleIpn(badMerchant).code()).isEqualTo("97");

    var statement = billingStatements.findById(statementId).orElseThrow();
    assertThat(statement.getPaidAt()).isNull();
    var stillPending = vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(statementId).getFirst();
    assertThat(stillPending.getStatus()).isEqualTo(VnPayAttemptStatus.PENDING);
    assertThat(stillPending.getIpnProcessedAt()).isNull();
  }

  @Test
  void vnpaySuccessfulIpnIsIdempotentAndReturnUrlDoesNotSettleInvoice() throws Exception {
    Long statementId = issuedStatement(tenant, YearMonth.from(RentalService.today()));
    String checkout = vnpayPayments.startPayment(statementId, tenant.getId(), "127.0.0.1");
    var attempt = vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(statementId).getFirst();
    var ipn = signedVnPayIpn(attempt, "00", "00", "710003");

    var returnData = vnpayPayments.returnResult(ipn, tenant.getId());
    assertThat(returnData.verified()).isTrue();
    assertThat(returnData.status()).isEqualTo("PENDING");
    mvc.perform(get("/tenant/billing/vnpay-return")
            .queryParams(ipn)
            .with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("không cập nhật trạng thái hóa đơn")));
    assertThat(billingStatements.findById(statementId).orElseThrow().getPaidAt()).isNull();

    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("00");
    Instant paidAt = billingStatements.findById(statementId).orElseThrow().getPaidAt();
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("02");
    var paid = billingStatements.findById(statementId).orElseThrow();
    assertThat(paid.getPaidAt()).isEqualTo(paidAt);
    assertThat(paid.getPaidAmount()).isEqualByComparingTo(paid.getTotalAmount());
    assertThat(paid.getPaymentMethod()).isEqualTo(PaymentMethod.VNPAY);
    assertThat(vnpayPayments.attemptsForStatement(statementId, tenant.getId(), Role.TENANT))
        .hasSize(1);
    assertThat(vnpayPayments.attemptsForStatement(statementId, owner.getId(), Role.LANDLORD))
        .hasSize(1);
    assertThatThrownBy(() -> vnpayPayments.attemptsForStatement(statementId, otherTenant.getId(), Role.TENANT))
        .isInstanceOf(BusinessException.class);
    assertThat(vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(statementId).getFirst().getStatus())
        .isEqualTo(VnPayAttemptStatus.SUCCEEDED);
    assertThat(checkout).contains("vnp_SecureHash=");
  }

  @Test
  void vnpayFailureLeavesInvoiceUnpaidAndAlreadyPaidInvoiceCannotBeSettledAgain() {
    Long statementId = issuedStatement(tenant, YearMonth.from(RentalService.today()));
    vnpayPayments.startPayment(statementId, tenant.getId(), "127.0.0.1");
    var attempt = vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(statementId).getFirst();
    assertThat(vnpayPayments.handleIpn(signedVnPayIpn(attempt, "51", "02", "710004")).code())
        .isEqualTo("00");
    assertThat(vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(statementId).getFirst().getStatus())
        .isEqualTo(VnPayAttemptStatus.FAILED);
    assertThat(billingStatements.findById(statementId).orElseThrow().getPaidAt()).isNull();

    Long paidStatementId = statementId;
    var unpaid = billingStatements.findById(paidStatementId).orElseThrow();
    vnpayPayments.startPayment(paidStatementId, tenant.getId(), "127.0.0.1");
    var pending = vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(paidStatementId).getFirst();
    assertThat(pending.getReference()).isNotEqualTo(attempt.getReference());
    LocalDateTime cashReceived = unpaid.getIssuedAt().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDateTime();
    billing.confirmCashPayment(paidStatementId, owner.getId(), cashReceived, unpaid.getTotalAmount());
    Instant originalPaidAt = billingStatements.findById(paidStatementId).orElseThrow().getPaidAt();

    assertThat(vnpayPayments.handleIpn(signedVnPayIpn(pending, "00", "00", "710005")).code())
        .isEqualTo("02");
    var stillPaid = billingStatements.findById(paidStatementId).orElseThrow();
    assertThat(stillPaid.getPaidAt()).isEqualTo(originalPaidAt);
    assertThat(stillPaid.getPaymentMethod()).isEqualTo(PaymentMethod.CASH);
    assertThat(vnpayAttempts.findByStatementIdOrderByCreatedAtDesc(paidStatementId).getFirst().getStatus())
        .isEqualTo(VnPayAttemptStatus.DUPLICATE);
    assertThatThrownBy(() -> vnpayPayments.startPayment(paidStatementId, tenant.getId(), "127.0.0.1"))
        .isInstanceOf(BusinessException.class);
  }

  @Autowired RentalDepositRepository depositRecords;
  @Autowired DepositEventRepository depositEvents;
  @Autowired DepositService deposits;
  @Autowired DepositQueryService depositQueries;
  @Autowired DepositJob depositJob;

  private void requireDeposit() {
    tx.executeWithoutResult(s -> listings.findByRoomId(roomId).orElseThrow()
        .setDeposit(new BigDecimal("1200000")));
  }

  private RentalDeposit reserved() {
    requireDeposit();
    Long tenancy = acceptedContractTenancy();
    return depositRecords.findByTenancyId(tenancy).orElseThrow();
  }

  private RentalDeposit deposit(Long id) {
    return depositRecords.findById(id).orElseThrow();
  }

  private MultiValueMap<String, String> depositIpn(Long id, boolean success) {
    String url = vnpayPayments.startDeposit(id, tenant.getId(), "127.0.0.1");
    assertThat(queryParameter(url, "vnp_ReturnUrl")).endsWith("/tenant/deposits");
    assertThat(queryParameter(url, "vnp_Amount")).isEqualTo("120000000");
    var ipn = new LinkedMultiValueMap<String, String>();
    ipn.set("vnp_TmnCode", "TESTCODE");
    ipn.set("vnp_Amount", queryParameter(url, "vnp_Amount"));
    ipn.set("vnp_TxnRef", queryParameter(url, "vnp_TxnRef"));
    ipn.set("vnp_TransactionNo", Long.toString(System.nanoTime()));
    ipn.set("vnp_ResponseCode", success ? "00" : "51");
    ipn.set("vnp_TransactionStatus", success ? "00" : "02");
    ipn.set("vnp_PayDate", DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        .format(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"))));
    ipn.set("vnp_SecureHash", signVnPayIpn(ipn));
    return ipn;
  }

  @Test
  void depositVnpayAuthenticatesAndHandlesRepeatedResults() throws Exception {
    Long id = reserved().getId();
    var failure = depositIpn(id, false);
    assertThat(vnpayPayments.handleIpn(failure).code()).isEqualTo("00");
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.PENDING_PAYMENT);
    var success = depositIpn(id, true);
    assertThatThrownBy(() -> deposits.cash(id, owner.getId())).isInstanceOf(BusinessException.class);
    mvc.perform(get("/tenant/deposits").params(success).with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk());
    assertThat(deposit(id).getPaidAt()).isNull();
    success.set("vnp_Amount", "10");
    assertThat(vnpayPayments.handleIpn(success).code()).isEqualTo("97");
    success.set("vnp_SecureHash", signVnPayIpn(success));
    assertThat(vnpayPayments.handleIpn(success).code()).isEqualTo("04");
    success.set("vnp_Amount", "120000000");
    success.set("vnp_SecureHash", signVnPayIpn(success));
    try (var pool = Executors.newFixedThreadPool(2)) {
      var one = pool.submit(() -> vnpayPayments.handleIpn(success).code());
      var two = pool.submit(() -> vnpayPayments.handleIpn(success).code());
      assertThat(List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder("00", "02");
    }
    assertThat(deposit(id).getMethod()).isEqualTo(PaymentMethod.VNPAY);
    assertThat(depositEvents.findByDepositIdOrderByIdDesc(id)).extracting(DepositEvent::getKind)
        .containsOnlyOnce("VNPAY", "FAILED");
    assertThat(depositQueries.overview(owner.getId(), true).held()).isEqualByComparingTo("1200000");
  }

  @Test
  void depositLateIpnCannotTakeRoomFromAnotherTenant() {
    Long id = reserved().getId();
    var ipn = depositIpn(id, true);
    tx.executeWithoutResult(s -> deposit(id).setDueAt(Instant.now().minusSeconds(1)));
    depositJob.run();
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.EXPIRED);
    assertThat(query.detail(roomId, null).publicVisible()).isTrue();
    Long next = send(otherTenant);
    rentals.decide(next, owner.getId(), true, "");
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("00");
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("02");
    assertThat(deposit(id).getPaidAt()).isNull();
    assertThat(deposit(id).outstandingExcess()).isEqualByComparingTo("1200000");
    assertThat(depositRecords.findByRequestId(next).orElseThrow().getStatus())
        .isEqualTo(DepositStatus.PENDING_PAYMENT);
    deposits.settle(id, owner.getId(), deposit(id).getVersion(), "EXCESS_RETURN",
        deposit(id).getAmount(), "Đã hoàn tại quầy");
    assertThat(deposit(id).outstandingExcess()).isZero();
    assertThat(depositQueries.overview(owner.getId(), true).held()).isZero();
  }

  @Test
  void depositCashRequiresTwoSignaturesThenSettlementPreservesSignedPdf() throws Exception {
    var d = reserved();
    Long id = d.getId(), tenancy = d.getTenancy().getId();
    assertThatThrownBy(() -> contractService.createDraft(tenancy, owner.getId()))
        .isInstanceOf(BusinessException.class);
    deposits.cash(id, owner.getId());
    assertThatThrownBy(() -> deposits.cash(id, owner.getId())).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> deposits.cancel(id, tenant.getId())).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> rentals.tenancy(tenancy, owner.getId(), "receive", RentalService.today(), "", false))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> deposits.settle(id, owner.getId(), deposit(id).getVersion(), "DEDUCT",
        BigDecimal.ONE, "Chưa kết thúc")).isInstanceOf(BusinessException.class);
    var draft = contractService.createDraft(tenancy, owner.getId()).current();
    assertThatThrownBy(() -> contractService.createRevision(tenancy, owner.getId(), "Bỏ thông tin cọc"))
        .isInstanceOf(BusinessException.class);
    contractService.sign(tenancy, tenant.getId(), Role.TENANT, contractSignature("DemoPassword123", draft));
    assertThat(rooms.findById(roomId).orElseThrow().getStatus()).isEqualTo(RoomStatus.RESERVED);
    contractService.sign(tenancy, owner.getId(), Role.LANDLORD, contractSignature("DemoPassword123", draft));
    assertThat(rooms.findById(roomId).orElseThrow().getStatus()).isEqualTo(RoomStatus.OCCUPIED);
    rentals.tenancy(tenancy, owner.getId(), "end", RentalService.today(), "Đã trả phòng", false);
    long version = deposit(id).getVersion();
    assertThatThrownBy(() -> deposits.settle(id, owner.getId(), version, "DEDUCT", BigDecimal.ONE, " "))
        .isInstanceOf(BusinessException.class);
    deposits.settle(id, owner.getId(), version, "REFUND", new BigDecimal("500000"), "Phiếu thu 1");
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.PARTIALLY_REFUNDED);
    assertThatThrownBy(() -> deposits.settle(id, owner.getId(), version, "REFUND",
        new BigDecimal("500000"), "Phiếu thu 1")).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> deposits.settle(id, owner.getId(), deposit(id).getVersion(), "DEDUCT",
        new BigDecimal("700001"), "Vượt số dư")).isInstanceOf(BusinessException.class);
    deposits.settle(id, owner.getId(), deposit(id).getVersion(), "DEDUCT", new BigDecimal("700000"), "Công nợ");
    var totals = depositQueries.overview(owner.getId(), true);
    assertThat(totals.held()).isZero();
    assertThat(totals.deducted()).isEqualByComparingTo("700000");
    assertThat(totals.refunded()).isEqualByComparingTo("500000");
    assertThat(contractService.view(tenancy, tenant.getId(), Role.TENANT).current().content())
        .isEqualTo(draft.content());
    var file = contractService.download(tenancy, 1, tenant.getId(), Role.TENANT);
    assertThat(pdfText(file.content())).contains("một triệu hai trăm nghìn đồng", "Đã thanh toán",
        "trực tiếp", "Khấu trừ", "Thời hạn hoàn trả", "1200000", draft.contentSha256());
    mvc.perform(get("/tenant/tenancies/" + tenancy + "/contract/versions/1/download")
        .with(user(tenant.getEmail()).roles("TENANT"))).andExpect(status().isOk())
        .andExpect(content().contentType("application/pdf"));
  }

  @Test
  void depositReminderCancellationOwnershipAndPages() throws Exception {
    requireDeposit();
    var userTenant = user(tenant.getEmail()).roles("TENANT");
    var landlord = user(owner.getEmail()).roles("LANDLORD");
    mvc.perform(get("/rooms/" + roomId).with(userTenant)).andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("thuê và đặt cọc")));
    mvc.perform(get("/landlord/rooms/" + roomId + "/edit").with(landlord)).andExpect(status().isOk());
    Long request = send(tenant);
    mvc.perform(get("/landlord/deposits").with(landlord)).andExpect(status().isOk());
    rentals.decide(request, owner.getId(), true, "");
    Long id = depositRecords.findByRequestId(request).orElseThrow().getId();
    tx.executeWithoutResult(s -> deposit(id).setDueAt(Instant.now().plusSeconds(600)));
    depositJob.run();
    depositJob.run();
    assertThat(depositEvents.findByDepositIdOrderByIdDesc(id)).extracting(DepositEvent::getKind)
        .containsOnlyOnce("REMINDER");
    for (var path : List.of("deposits", "tenancies", "requests")) {
      mvc.perform(get("/tenant/" + path).with(userTenant)).andExpect(status().isOk());
      mvc.perform(get("/landlord/" + path).with(landlord)).andExpect(status().isOk());
    }
    mvc.perform(get("/tenant/notifications").with(userTenant)).andExpect(status().isOk());
    mvc.perform(post("/landlord/deposits/" + id + "/cash").with(csrf()).with(userTenant))
        .andExpect(status().isForbidden());
    mvc.perform(post("/landlord/deposits/" + id + "/cash").with(landlord)).andExpect(status().isForbidden());
    assertThatThrownBy(() -> deposits.cash(id, otherOwner.getId())).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> deposits.cancel(id, otherTenant.getId())).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> vnpayPayments.startDeposit(id, otherTenant.getId(), "127.0.0.1"))
        .isInstanceOf(BusinessException.class);
    assertThat(depositQueries.overview(otherOwner.getId(), true).rows()).isEmpty();
    assertThat(depositQueries.overview(otherTenant.getId(), false).rows()).isEmpty();
    deposits.cancel(id, tenant.getId());
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.CANCELLED);
    assertThat(query.detail(roomId, null).publicVisible()).isTrue();
  }

  @Test
  void depositCompetingApprovalsHaveOneWinner() throws Exception {
    requireDeposit();
    assertSingleApproval();
    assertThat(depositRecords.findByRoomLandlordIdOrderByIdDesc(owner.getId()))
        .extracting(RentalDeposit::getStatus)
        .containsExactlyInAnyOrder(DepositStatus.PENDING_PAYMENT, DepositStatus.REJECTED);
  }

  @Test
  void depositPaidHoldExpiresAndAllowsFullManualRefund() throws Exception {
    var d = reserved();
    Long id = d.getId();
    deposits.cash(id, owner.getId());
    tx.executeWithoutResult(s -> deposit(id).setHoldUntil(Instant.now().minusSeconds(1)));
    depositJob.run();
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.SETTLING);
    assertThat(rooms.findById(roomId).orElseThrow().getStatus()).isEqualTo(RoomStatus.AVAILABLE);
    mvc.perform(get("/landlord/deposits").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    assertThatThrownBy(() -> deposits.settle(id, otherOwner.getId(), deposit(id).getVersion(),
        "DEDUCT", d.getAmount(), "Không có quyền")).isInstanceOf(BusinessException.class);
    deposits.settle(id, owner.getId(), deposit(id).getVersion(), "REFUND", d.getAmount(), "Đã hoàn");
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.REFUNDED);
    assertThat(deposit(id).balance()).isZero();
  }

  @Test
  void depositRejectsStaleTermsAndSnapshotsCurrentTerms() {
    var room = query.detail(roomId, null);
    requireDeposit();
    var stale = new Forms.Request();
    stale.setListingVersion(room.version());
    stale.setRequestedMoveIn(RentalService.today());
    assertThatThrownBy(() -> rentals.send(roomId, tenant.getId(), stale))
        .isInstanceOf(BusinessException.class);
    Long first = send(tenant);
    rentals.cancel(first, tenant.getId());
    assertThat(depositRecords.findByRequestId(first).orElseThrow().getStatus())
        .isEqualTo(DepositStatus.CANCELLED);
    Long next = send(tenant);
    rentals.decide(next, owner.getId(), false, "Đã có khách");
    assertThat(depositRecords.findByRequestId(next).orElseThrow().getStatus())
        .isEqualTo(DepositStatus.REJECTED);
    tx.executeWithoutResult(s -> listings.findByRoomId(roomId).orElseThrow().getTerms().setHoldDays(4));
    assertThat(depositRecords.findByRequestId(next).orElseThrow().getTerms().getHoldDays()).isEqualTo(7);
  }

  @Test
  void depositCancellationWithOpenCheckoutRefundsOnlyTheLateMoney() {
    var d = reserved();
    Long id = d.getId();
    var ipn = depositIpn(id, true);
    deposits.cancel(id, tenant.getId());
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("00");
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.CANCELLED);
    assertThat(deposit(id).balance()).isZero();
    assertThat(deposit(id).outstandingExcess()).isEqualByComparingTo(d.getAmount());
    assertThatThrownBy(() -> deposits.settle(id, owner.getId(), deposit(id).getVersion(),
        "DEDUCT", d.getAmount(), "Không được trừ tiền thừa")).isInstanceOf(BusinessException.class);
  }

  @Test
  void depositFullDeductionAndConfirmationGuard() throws Exception {
    var d = reserved();
    Long id = d.getId();
    deposits.cash(id, owner.getId());
    rentals.tenancy(d.getTenancy().getId(), owner.getId(), "cancel", null, "Hai bên hủy", false);
    mvc.perform(post("/landlord/deposits/" + id + "/settle")
        .with(user(owner.getEmail()).roles("LANDLORD")).with(csrf())
        .param("version", Long.toString(deposit(id).getVersion())).param("action", "REFUND")
        .param("reason", "Chưa xác nhận").param("amount", "1200000"))
        .andExpect(status().isConflict());
    assertThat(deposit(id).balance()).isEqualByComparingTo(d.getAmount());
    deposits.settle(id, owner.getId(), deposit(id).getVersion(), "DEDUCT", d.getAmount(), "Theo biên bản");
    assertThat(deposit(id).getStatus()).isEqualTo(DepositStatus.DEDUCTED);
    assertThat(deposit(id).balance()).isZero();
  }

  @Autowired PayoutService payouts;
  @Autowired PayoutAccountRepository payoutAccounts;
  @Autowired TransferService transfers;
  @Autowired BankTransferRepository transferRecords;
  @Autowired PlanService plans;
  @Autowired PlanReminderJob renewals;
  @Autowired PlatformDashboard dashboard;
  @Autowired OwnerPlanRepository subscriptions;
  @Autowired PlatformPaymentService platform;
  @Autowired ServiceOrderRepository orders;
  @Autowired ListingPromotionRepository promotions;

  @Test
  void adminOverviewUsesActualMoveInDatesAndLinksToWaitingListings() throws Exception {
    Long tenancyId = activeTenancy(roomId, tenant);
    LocalDate day = RentalService.today().minusDays(9);
    Instant requested = day.atTime(11, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant();
    var before = adminService.rentalActivity(admin.getId(), day, day).points().getFirst();
    tx.executeWithoutResult(status -> {
      var tenancy = tenancies.findById(tenancyId).orElseThrow();
      tenancy.getRequest().setCreatedAt(requested);
      tenancy.setActualStartDate(day);
      var listing = listings.findByRoomId(roomId).orElseThrow();
      listing.setModerationStatus(ListingStatus.PENDING_REVIEW);
      listing.setVisible(false);
      listing.setTitle("+Phòng, \"chờ duyệt\"");
      listing.setSubmittedAt(Instant.now().minus(Duration.ofDays(4)));
      listing.setReviewedAt(Instant.now().minus(Duration.ofDays(5)));
    });
    var activity = adminService.rentalActivity(admin.getId(), day, day).points().getFirst();
    assertThat(activity.first().subtract(before.first())).isEqualByComparingTo("1");
    assertThat(activity.second().subtract(before.second())).isEqualByComparingTo("1");

    var moderator = user(admin.getEmail()).roles("ADMIN");
    mvc.perform(get("/admin").param("from", day.toString()).param("to", day.toString()).with(moderator))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("/admin/listings?waitAge=OVER_THREE_DAYS")));
    mvc.perform(get("/admin/listings").param("waitAge", "OVER_THREE_DAYS").with(moderator))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("/admin/listings/" + roomId + "/moderate")));
    mvc.perform(get("/admin/listings").param("waitAge", "UNDER_DAY").with(moderator))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.not(
            org.hamcrest.Matchers.containsString("/admin/listings/" + roomId + "/moderate"))));

    var weekly = mvc.perform(get("/admin/rental-activity.csv")
            .param("from", day.toString()).param("to", day.toString()).with(moderator))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition",
            "attachment; filename=\"hoat-dong-thue-theo-tuan_" + day + "_" + day + ".csv\""))
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(weekly).startsWith("\uFEFFTừ ngày,Đến ngày,Yêu cầu thuê mới,Bắt đầu thuê thực tế\r\n");
    assertThat(weekly.lines().skip(1)).containsExactly(
        "\"%s\",\"%s\",%s,%s".formatted(day, day, activity.first(), activity.second()));

    var waiting = mvc.perform(get("/admin/listings/waiting.csv").param("waitAge", "OVER_THREE_DAYS").with(moderator))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(waiting).contains("\"'+Phòng, \"\"chờ duyệt\"\"\"", "Trên 3 ngày");
    mvc.perform(get("/admin/listings/waiting.csv").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isForbidden());
  }

  @Test
  void adminServicesSeparatesRevenueAndFiltersPendingWork() throws Exception {
    var oldBank = payouts.register(owner.getId(), "BIDV", "00122224444", "HO SO CHO LAU", "DemoPassword123");
    var newBank = payouts.register(owner.getId(), "BIDV", "00122225555", "HO SO MOI GUI", "DemoPassword123");
    tx.executeWithoutResult(status -> payoutAccounts.findById(oldBank.getId()).orElseThrow()
        .setCreatedAt(Instant.now().minus(Duration.ofDays(5))));
    var before = dashboard.admin(admin.getId());
    var subscription = serviceIpn("PRO", null, "");
    vnpayPayments.handleIpn(subscription);
    var advert = serviceIpn("FEATURED", roomId, "");
    vnpayPayments.handleIpn(advert);
    var late = serviceIpn("BUSINESS", null, "");
    String reviewReference = late.getFirst("vnp_TxnRef");
    tx.executeWithoutResult(status -> orders.findByReference(reviewReference).orElseThrow()
        .setExpiresAt(Instant.now().minusSeconds(1)));
    vnpayPayments.handleIpn(late);
    var after = dashboard.admin(admin.getId());
    var currentMonth = after.revenue().points().getLast();
    var oldMonth = before.revenue().points().getLast();
    assertThat(currentMonth.first().subtract(oldMonth.first())).isEqualByComparingTo(plans.offer("PRO").price());
    assertThat(currentMonth.second().subtract(oldMonth.second())).isEqualByComparingTo(plans.offer("FEATURED").price());
    assertThat(after.reviewCount()).isEqualTo(before.reviewCount() + 1);
    assertThat(after.review().subtract(before.review())).isEqualByComparingTo(plans.offer("BUSINESS").price());

    var moderator = user(admin.getEmail()).roles("ADMIN");
    mvc.perform(get("/admin/services").param("bankAge", "OVER_THREE_DAYS").param("reviewOnly", "true")
            .with(moderator))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("#service-orders")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("/admin/services/accounts/" + oldBank.getId())))
        .andExpect(content().string(org.hamcrest.Matchers.containsString(reviewReference)))
        .andExpect(content().string(org.hamcrest.Matchers.not(
            org.hamcrest.Matchers.containsString("/admin/services/accounts/" + newBank.getId() + "\""))))
        .andExpect(content().string(org.hamcrest.Matchers.not(
            org.hamcrest.Matchers.containsString(subscription.getFirst("vnp_TxnRef")))));

    String today = RentalService.today().toString();
    var orderCsv = mvc.perform(get("/admin/services/orders.csv").param("orderStatus", "PAID")
            .param("orderFrom", today).param("orderTo", today).with(moderator))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(orderCsv).contains("Số tiền đơn (VND)", "\"Sandbox\"", subscription.getFirst("vnp_TxnRef"),
        advert.getFirst("vnp_TxnRef")).doesNotContain(reviewReference);
    var noOrders = mvc.perform(get("/admin/services/orders.csv").param("orderStatus", "PAID")
            .param("orderTo", "2000-01-01").with(moderator))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(noOrders.lines().count()).isEqualTo(1);

    var monthly = mvc.perform(get("/admin/services/revenue.csv").with(moderator))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(monthly.lines().count()).isEqualTo(7);
    assertThat(monthly.lines().toList().getLast()).isEqualTo("\"%s\",%s,%s,%s,\"Sandbox\"".formatted(
        YearMonth.from(currentMonth.from()), currentMonth.first().stripTrailingZeros().toPlainString(),
        currentMonth.second().stripTrailingZeros().toPlainString(),
        currentMonth.first().add(currentMonth.second()).stripTrailingZeros().toPlainString()));

    var bankCsv = mvc.perform(get("/admin/services/banks/waiting.csv").param("bankAge", "OVER_THREE_DAYS")
            .with(moderator))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(bankCsv).contains("\"****4444\"", "Trên 3 ngày")
        .doesNotContain(oldBank.getAccountNumber(), owner.getEmail(), "HO SO CHO LAU", "****5555");
  }

  private Long bank(String number) {
    var b = payouts.register(owner.getId(), "BIDV", number, "NGUYEN VAN A", "DemoPassword123");
    payouts.review(admin.getId(), b.getId(), true, "Đã đối chiếu tài khoản thử");
    return b.getId();
  }

  private MultiValueMap<String, String> serviceIpn(String product, Long room, String coupon) {
    String url = vnpayPayments.startService(owner.getId(), product, room, coupon, "127.0.0.1");
    assertThat(queryParameter(url, "vnp_ReturnUrl")).endsWith("/landlord/services");
    var params = new LinkedMultiValueMap<String, String>();
    params.set("vnp_TmnCode", "TESTCODE");
    params.set("vnp_TxnRef", queryParameter(url, "vnp_TxnRef"));
    params.set("vnp_Amount", queryParameter(url, "vnp_Amount"));
    params.set("vnp_ResponseCode", "00");
    params.set("vnp_TransactionStatus", "00");
    params.set("vnp_TransactionNo", Long.toString(System.nanoTime()));
    params.set("vnp_SecureHash", signVnPayIpn(params));
    return params;
  }

  @Test
  void platformBankApprovalQrSnapshotAndCashSeparation() throws Exception {
    var d = reserved();
    Long id = d.getId();
    assertThatThrownBy(() -> transfers.open(tenant.getId(), "deposit", id))
        .isInstanceOf(BusinessException.class);
    var first = payouts.register(owner.getId(), "BIDV", "00123456789", "NGUYEN VAN A", "DemoPassword123");
    assertThatThrownBy(() -> payouts.review(otherOwner.getId(), first.getId(), true, "ok"))
        .isInstanceOf(BusinessException.class);
    mvc.perform(get("/admin/services").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
    payouts.review(admin.getId(), first.getId(), true, "Đối chiếu");
    Long qr = transfers.open(tenant.getId(), "deposit", id);
    payouts.prefer(owner.getId(), bank("00222222555"), "DemoPassword123");
    assertThat(transfers.open(tenant.getId(), "deposit", id)).isEqualTo(qr);
    var detail = transfers.view(tenant.getId(), qr);
    assertThat(detail.bank().getId()).isEqualTo(first.getId());
    String data = VietQr.payload(detail.bank(), detail.transfer());
    assertThat(data).contains("970418", "00123456789", "QRIBFTTA", "54071200000", detail.transfer().getReference());
    byte[] png = transfers.image(tenant.getId(), qr);
    var img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
    var source = new com.google.zxing.RGBLuminanceSource(360, 360, img.getRGB(0,0,360,360,null,0,360));
    var bitmap = new com.google.zxing.BinaryBitmap(new com.google.zxing.common.HybridBinarizer(source));
    assertThat(new com.google.zxing.qrcode.QRCodeReader().decode(bitmap).getText()).isEqualTo(data);
    assertThatThrownBy(() -> transfers.image(otherTenant.getId(), qr)).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> transfers.confirm(otherOwner.getId(), qr, "abc")).isInstanceOf(BusinessException.class);
    transfers.report(tenant.getId(), qr);
    assertThat(deposit(id).getPaidAt()).isNull();
    mvc.perform(get("/tenant/transfers/" + qr).with(user(tenant.getEmail()).roles("TENANT"))).andExpect(status().isOk());
    mvc.perform(get("/landlord/transfers").with(user(owner.getEmail()).roles("LANDLORD"))).andExpect(status().isOk());
    mvc.perform(get("/tenant/transfers").with(user(tenant.getEmail()).roles("TENANT"))).andExpect(status().isOk());
    transfers.confirm(owner.getId(), qr, "FT-123");
    assertThat(deposit(id).getMethod()).isEqualTo(PaymentMethod.VIETQR);
    assertThat(contractService.createDraft(d.getTenancy().getId(), owner.getId()).current().content()).contains("VIETQR");
    assertThatThrownBy(() -> transfers.confirm(owner.getId(), qr, "FT-123")).isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> deposits.cash(id, owner.getId())).isInstanceOf(BusinessException.class);
  }

  @Test
  void platformWebhookAuthenticatesRawBytesMatchesAndDeduplicates() throws Exception {
    Long bank = bank("00012345099");
    vnpayPayments.handleIpn(serviceIpn("PRO", null, ""));
    Long bill = issuedStatement(tenant, YearMonth.from(RentalService.today()));
    Long qr = transfers.open(tenant.getId(), "bill", bill);
    var t = transferRecords.findById(qr).orElseThrow();
    String body = """
        {"id":15242,"gateway":"BIDV","accountNumber":"00012345099","transferType":"in",
         "code":"%s","transferAmount":%s,"content":"test"}
        """.formatted(t.getReference(),t.getAmount());
    String timestamp = Long.toString(Instant.now().getEpochSecond());
    var mac = javax.crypto.Mac.getInstance("HmacSHA256");
    String secret = UUID.randomUUID().toString();
    mac.init(new javax.crypto.spec.SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String signature = "sha256=" + HexFormat.of().formatHex(
        mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
    String key = "SEPAY_SECRET_" + bank;
    String old = System.setProperty(key, secret);
    try {
      String path = "/sepay/webhook/" + bank;
      mvc.perform(post(path).contentType("application/json").content(body+" ")
          .header("X-SePay-Timestamp",timestamp).header("X-SePay-Signature",signature))
          .andExpect(status().isUnauthorized());
      assertThat(billingStatements.findById(bill).orElseThrow().getPaidAt()).isNull();
      for (int i=0; i<2; i++)
        mvc.perform(post(path).contentType("application/json").content(body)
            .header("X-SePay-Timestamp",timestamp).header("X-SePay-Signature",signature))
            .andExpect(status().isOk());
    } finally {
      if (old == null) System.clearProperty(key);
      else System.setProperty(key, old);
    }
    assertThat(transfers.receipts(owner.getId())).hasSize(1);
    assertThat(billingStatements.findById(bill).orElseThrow().getPaymentMethod()).isEqualTo(PaymentMethod.VIETQR);
    assertThatThrownBy(() -> transfers.confirm(owner.getId(), qr, "FT123")).isInstanceOf(BusinessException.class);
  }

  @Test
  void platformCancelledQrAndAmountMismatchRequireReview() {
    var d = reserved();
    var bank = bank("00071123456");
    vnpayPayments.handleIpn(serviceIpn("PRO", null, ""));
    Long qr = transfers.open(tenant.getId(), "deposit", d.getId());
    var t = transferRecords.findById(qr).orElseThrow();
    assertThat(transfers.reconcile(bank, "BIDV", "1234", t.getReference(), t.getAmount(), "11")).isFalse();
    transfers.reconcile(bank, "BIDV", "00071123456", t.getReference(), BigDecimal.ONE, "12");
    assertThat(deposit(d.getId()).getPaidAt()).isNull();
    deposits.cancel(d.getId(), tenant.getId());
    transfers.reconcile(bank, "BIDV", "00071123456", t.getReference(), t.getAmount(), "13");
    assertThat(transfers.receipts(owner.getId())).extracting(BankReceipt::getOutcome)
        .containsExactly("REVIEW", "AMOUNT");
    assertThat(deposit(d.getId()).getStatus()).isEqualTo(DepositStatus.CANCELLED);
    assertThat(rooms.findById(roomId).orElseThrow().getStatus()).isEqualTo(RoomStatus.AVAILABLE);
  }

  @Test
  void platformCouponRenewUpgradeLimitAndExpiry() throws Exception {
    String code = "AB" + owner.getId();
    plans.coupon(admin.getId(), code, 10, RentalService.today(), true);
    var ipn = serviceIpn("BASIC", null, code);
    assertThat(ipn.getFirst("vnp_Amount")).isEqualTo("4410000");
    mvc.perform(get("/landlord/services").params(ipn).with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    assertThat(plans.limit(owner.getId())).isEqualTo(3);
    ipn.set("vnp_Amount", "100");
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("97");
    ipn.set("vnp_SecureHash",signVnPayIpn(ipn));
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("04");
    ipn.set("vnp_Amount","4410000");
    ipn.set("vnp_SecureHash",signVnPayIpn(ipn));
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("00");
    assertThat(vnpayPayments.handleIpn(ipn).code()).isEqualTo("02");
    var first = plans.active(owner.getId()).orElseThrow();
    assertThat(first.getRoomLimit()).isEqualTo(15);
    vnpayPayments.handleIpn(serviceIpn("BASIC", null, ""));
    assertThat(plans.active(owner.getId()).orElseThrow().getExpiresAt()).isAfter(first.getExpiresAt().plus(Duration.ofDays(29)));
    vnpayPayments.handleIpn(serviceIpn("PRO", null, ""));
    assertThat(plans.limit(owner.getId())).isEqualTo(50);
    assertThatThrownBy(() -> serviceIpn("BASIC", null, "")).isInstanceOf(BusinessException.class);
    tx.executeWithoutResult(s -> plans.active(owner.getId()).orElseThrow().setExpiresAt(Instant.now().plusSeconds(8000)));
    renewals.run();
    renewals.run();
    assertThat(plans.active(owner.getId()).orElseThrow().getReminderDays()).isOne();
    tx.executeWithoutResult(s -> plans.active(owner.getId()).orElseThrow().setExpiresAt(Instant.now().minusSeconds(1)));
    assertThat(plans.limit(owner.getId())).isEqualTo(3);
    assertThat(query.owned(owner.getId())).hasSize(1);
    mvc.perform(get("/admin/services").with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
    mvc.perform(post("/landlord/services/buy").with(user(owner.getEmail()).roles("LANDLORD"))
        .param("product","PRO")).andExpect(status().isForbidden());
    assertThatThrownBy(() -> dashboard.admin(owner.getId())).isInstanceOf(BusinessException.class);
  }

  @Test
  void platformPromotionsRespectVisibilityAndLatePayment() {
    assertThatThrownBy(() -> vnpayPayments.startService(otherOwner.getId(), "VIP", roomId, "", "127.0.0.1"))
        .isInstanceOf(BusinessException.class);
    var before = dashboard.admin(admin.getId()).total();
    vnpayPayments.handleIpn(serviceIpn("PREMIUM", roomId, ""));
    assertThat(query.search(null,null,null,null,null,null,null,null,null,"newest",0)
        .getContent().getFirst().id()).isEqualTo(roomId);
    assertThat(query.detail(roomId, null).promotion()).isEqualTo(3);
    assertThat(dashboard.admin(admin.getId()).total().subtract(before)).isEqualByComparingTo("100000");
    var pending = serviceIpn("BUMP", roomId, "");
    listingService.action(roomId, owner.getId(), "hide");
    vnpayPayments.handleIpn(pending);
    var late = dashboard.history(owner.getId()).getFirst();
    assertThat(late.getState()).isEqualTo("REVIEW");
    platform.refunded(admin.getId(), late.getId(), "Mã FT123");
    assertThat(promotions.findByRoomId(roomId).orElseThrow().getBumpedAt()).isNull();
    var plan = serviceIpn("PRO", null, "");
    tx.executeWithoutResult(s -> orders.findByReference(plan.getFirst("vnp_TxnRef"))
        .orElseThrow().setExpiresAt(Instant.now().minusSeconds(1)));
    vnpayPayments.handleIpn(plan);
    assertThat(plans.active(owner.getId())).isEmpty();
    assertThat(dashboard.history(owner.getId()).getFirst().getState()).isEqualTo("REVIEW");
    assertThat(dashboard.admin(admin.getId()).total().subtract(before)).isEqualByComparingTo("100000");
  }

  @Test
  void platformLimitSurvivesConcurrentCreationAndAllowsExistingEdits() throws Exception {
    var form = query.edit(roomId, owner.getId());
    var other = query.edit(roomId, owner.getId());
    form.setRoomId(null);
    other.setRoomId(null);
    var first = listingService.save(owner.getId(), form, List.of());
    var third = query.edit(roomId, owner.getId());
    third.setRoomId(null);
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var futures = List.of(other, third).stream().map(candidate -> pool.submit(() -> {
        start.await();
        try {
          listingService.save(owner.getId(), candidate, List.of());
          return true;
        } catch (BusinessException limit) {
          assertThat(limit).hasMessageContaining("hạn mức");
          return false;
        }
      })).toList();
      start.countDown();
      assertThat(List.of(futures.get(0).get(10, TimeUnit.SECONDS), futures.get(1).get(10, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    }
    assertThat(plans.usage(owner.getId())).isEqualTo(3);
    var current = query.edit(first, owner.getId());
    current.setTitle("Vẫn được sửa");
    listingService.save(owner.getId(), current, List.of());
    listingService.action(first, owner.getId(), "archive");
    assertThat(plans.usage(owner.getId())).isEqualTo(2);
    listingService.action(first, owner.getId(), "restore");
    assertThat(plans.usage(owner.getId())).isEqualTo(3);
  }

  @Test
  void platformManualBillAndInactiveAutomaticMatching() {
    Long account = bank("00044445555");
    Long bill = issuedStatement(tenant, YearMonth.from(RentalService.today()));
    Long id = transfers.open(tenant.getId(), "bill", bill);
    var t = transferRecords.findById(id).orElseThrow();
    transfers.reconcile(account, "BIDV", "00044445555", t.getReference(), t.getAmount(), "991");
    assertThat(transfers.receipts(owner.getId()).getFirst().getOutcome()).isEqualTo("MANUAL");
    assertThat(billingStatements.findById(bill).orElseThrow().getPaidAt()).isNull();
    transfers.confirm(owner.getId(), id, "BANK-444");
    assertThat(billingStatements.findById(bill).orElseThrow().getPaymentMethod()).isEqualTo(PaymentMethod.VIETQR);
    assertThat(dashboard.monthly(owner.getId())).isEmpty();
    vnpayPayments.handleIpn(serviceIpn("BASIC", null, ""));
    assertThat(dashboard.monthly(owner.getId())).singleElement().satisfies(m -> {
      assertThat(m.rentPaid()).isEqualByComparingTo("2500000");
      assertThat(m.outstanding()).isZero();
    });
  }

  @Test
  void platformOrderFailureDoesNotGrantServiceOrRevenue() {
    var before = dashboard.admin(admin.getId()).total();
    var fail = serviceIpn("BUSINESS", null, "");
    fail.set("vnp_TransactionStatus", "02");
    fail.set("vnp_SecureHash", signVnPayIpn(fail));
    assertThat(vnpayPayments.handleIpn(fail).code()).isEqualTo("00");
    assertThat(vnpayPayments.handleIpn(fail).code()).isEqualTo("02");
    assertThat(plans.active(owner.getId())).isEmpty();
    assertThat(dashboard.admin(admin.getId()).total()).isEqualByComparingTo(before);
    assertThatThrownBy(() -> plans.configure(owner.getId(), plans.offer("FREE")))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> serviceIpn("BASIC", null, "INVALID"))
        .isInstanceOf(BusinessException.class);
  }

  private Long issuedStatement(Account targetTenant, YearMonth period) {
    Long tenancyId = activeTenancy(roomId, targetTenant);
    Long statementId = billing.createDraft(
        tenancyId, owner.getId(), billingDraft(period, "0", "0", "0", "0", 1));
    billing.issue(statementId, owner.getId());
    return statementId;
  }

  private MultiValueMap<String, String> signedVnPayIpn(
      VnPayPaymentAttempt attempt, String responseCode, String transactionStatus, String transactionNo) {
    var parameters = new LinkedMultiValueMap<String, String>();
    parameters.add("vnp_TmnCode", "TESTCODE");
    parameters.add("vnp_TxnRef", attempt.getReference());
    parameters.add("vnp_Amount", attempt.getAmount().movePointRight(2).toBigIntegerExact().toString());
    parameters.add("vnp_BankCode", "NCB");
    parameters.add("vnp_OrderInfo", "Test thanh toan hoa don");
    parameters.add("vnp_PayDate", DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
        .format(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusMinutes(1)));
    parameters.add("vnp_ResponseCode", responseCode);
    parameters.add("vnp_TransactionStatus", transactionStatus);
    parameters.add("vnp_TransactionNo", transactionNo);
    parameters.add("vnp_SecureHash", signVnPayIpn(parameters));
    return parameters;
  }

  private String signVnPayIpn(MultiValueMap<String, String> parameters) {
    Map<String, String> values = new TreeMap<>();
    parameters.forEach((key, entries) -> {
      if (!"vnp_SecureHash".equals(key) && entries.size() == 1)
        values.put(key, entries.getFirst());
    });
    return VnPaySignature.sign(values, "test-only-vnpay-secret-do-not-use-in-production");
  }

  private String queryParameter(String url, String name) {
    return queryParameters(url).get(name);
  }

  private Map<String, String> queryParameters(String url) {
    return Arrays.stream(url.substring(url.indexOf('?') + 1).split("&"))
        .map(part -> part.split("=", 2))
        .collect(java.util.stream.Collectors.toMap(
            parts -> URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
            parts -> URLDecoder.decode(parts[1], StandardCharsets.UTF_8)));
  }

  private String pdfText(byte[] bytes) {
    try (var pdf = org.apache.pdfbox.Loader.loadPDF(bytes)) {
      return new org.apache.pdfbox.text.PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
    } catch (java.io.IOException ex) {
      throw new AssertionError(ex);
    }
  }

  private Long acceptedContractTenancy() {
    Long requestId = send(tenant);
    rentals.decide(requestId, owner.getId(), true, "");
    return tenancies.findByRequestId(requestId).orElseThrow().getId();
  }

  private Long activeTenancy(Long targetRoomId, Account targetTenant) {
    var requestForm = new Forms.Request();
    requestForm.setRequestedMoveIn(RentalService.today());
    requestForm.setMessage("Đăng ký thuê để kiểm tra bảng kê");
    rentals.send(targetRoomId, targetTenant.getId(), requestForm);
    Long requestId = rentals.requests(targetTenant.getId(), false).get(0).id();
    rentals.decide(requestId, owner.getId(), true, "");
    var tenancy = tenancies.findByRequestId(requestId).orElseThrow();
    rentals.tenancy(tenancy.getId(), owner.getId(), "receive", RentalService.today(), "", false);
    return tenancy.getId();
  }

  private Forms.BillingDraft billingDraft(
      YearMonth period,
      String electricityStart,
      String electricityEnd,
      String waterStart,
      String waterEnd,
      int waterPeople) {
    var form = new Forms.BillingDraft();
    form.setPeriod(period.toString());
    form.setElectricityStart(new BigDecimal(electricityStart));
    form.setElectricityEnd(new BigDecimal(electricityEnd));
    form.setWaterStart(new BigDecimal(waterStart));
    form.setWaterEnd(new BigDecimal(waterEnd));
    form.setWaterPersonCount(waterPeople);
    return form;
  }

  private Forms.ContractSignature contractSignature(
      String password, RentalContractService.VersionView version) {
    var form = new Forms.ContractSignature();
    form.setCurrentPassword(password);
    form.setConfirmed(true);
    form.setVersionNumber(version.number());
    form.setContentSha256(version.contentSha256());
    return form;
  }

  private org.springframework.data.domain.Page<com.quanlyphongtro.dto.Views.RoomCard> geoSearch(
      BigDecimal radius, BigDecimal minRent, String province, Long category, String order, int page) {
    return query.search(null, province, "Minh Khai", minRent, null, null, null, category, null,
        order, page, BigDecimal.ZERO, BigDecimal.ZERO, radius, "Điểm đã chọn", true);
  }

  private Long addVisibleRoom(Room template, int index) {
    var room = new Room();
    room.setLandlord(owner);
    room.setCategory(template.getCategory());
    room.setCode("GEO" + UUID.randomUUID());
    room.setProvince("Hà Nội");
    room.setWard("Minh Khai");
    room.setAddressLine("Địa chỉ tọa độ test " + index);
    room.setLatitude(BigDecimal.ZERO);
    room.setLongitude(BigDecimal.ZERO);
    room.setArea(new BigDecimal("25"));
    room.setMaxOccupants(2);
    room.setStatus(RoomStatus.AVAILABLE);
    rooms.save(room);
    var listing = new Listing();
    listing.setRoom(room);
    listing.setTitle("Phòng tọa độ test " + index);
    listing.setDescription("Dữ liệu kiểm thử tìm kiếm theo bán kính");
    listing.setMonthlyRent(new BigDecimal("3100000"));
    listing.setDeposit(BigDecimal.ZERO);
    listing.setElectricityUnitPrice(BigDecimal.ZERO);
    listing.setWaterUnitPrice(BigDecimal.ZERO);
    listing.setServiceFee(BigDecimal.ZERO);
    listing.setWaterBillingMethod(WaterBillingMethod.PER_M3);
    listing.setAvailableFrom(RentalService.today());
    listing.setModerationStatus(ListingStatus.APPROVED);
    listing.setVisible(true);
    listings.save(listing);
    return room.getId();
  }

  @Test
  void allRolePagesRenderAndNoTemplateErrors() throws Exception {
    for (String p :
        List.of(
            "/auth/login",
            "/auth/register",
            "/auth/forgot",
            "/auth/reset?token=test",
            "/rooms/" + roomId)) mvc.perform(get(p)).andExpect(status().isOk());
    for (String p :
        List.of("/profile", "/tenant/requests", "/tenant/tenancies", "/tenant/favorites", "/tenant/billing"))
      mvc.perform(get(p).with(user(tenant.getEmail()).roles("TENANT"))).andExpect(status().isOk());
    for (String p :
        List.of(
            "/landlord/rooms",
            "/landlord/rooms/new",
            "/landlord/rooms/" + roomId + "/edit",
            "/landlord/requests",
            "/landlord/tenancies",
            "/landlord/billing"))
      mvc.perform(get(p).with(user(owner.getEmail()).roles("LANDLORD"))).andExpect(status().isOk());
    for (String p :
        List.of(
            "/admin",
            "/admin/users",
            "/admin/listings",
            "/admin/reviews",
            "/admin/catalog",
            "/admin/report.csv"))
      mvc.perform(get(p).with(user(admin.getEmail()).roles("ADMIN"))).andExpect(status().isOk());
  }

  @Test
  void directMessagesAreRestrictedToTheTenantAndRoomOwner() throws Exception {
    Long conversationId = directMessaging.startForTenant(roomId, tenant.getId());
    directMessaging.send(conversationId, tenant.getId(), "Xin chào chủ trọ");

    mvc.perform(get("/messages/" + conversationId).with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk());
    mvc.perform(get("/messages/" + conversationId).with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    mvc.perform(get("/messages").with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk());
    mvc.perform(get("/messages").with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk());
    mvc.perform(get("/messages/" + conversationId).with(user(otherTenant.getEmail()).roles("TENANT")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/messages/" + conversationId).with(user(otherOwner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/messages/" + conversationId).with(user(admin.getEmail()).roles("ADMIN")))
        .andExpect(status().isForbidden());
    assertThatThrownBy(() -> directMessaging.startForTenant(roomId, owner.getId()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void directMessageStartRequiresPublicListingAndExistingThreadsRemainAvailableWhenHidden() {
    Long conversationId = directMessaging.startForTenant(roomId, tenant.getId());
    listingService.action(roomId, owner.getId(), "hide");

    assertThatThrownBy(() -> directMessaging.startForTenant(roomId, otherTenant.getId()))
        .isInstanceOf(BusinessException.class);
    assertThat(directMessaging.thread(conversationId, tenant.getId(), 0).readOnly()).isFalse();
    directMessaging.send(conversationId, tenant.getId(), "Tôi vẫn muốn hỏi về phòng.");

    var listing = listings.findByRoomId(roomId).orElseThrow();
    listingService.moderate(roomId, admin.getId(), "block", "Kiểm tra bài bị chặn", listing.getVersion());
    assertThat(directMessaging.thread(conversationId, tenant.getId(), 0).readOnly()).isTrue();
    assertThatThrownBy(() -> directMessaging.send(conversationId, tenant.getId(), "Tin mới"))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void concurrentDirectConversationStartsUseTheUniqueRoomTenantPair() throws Exception {
    int workers = 8;
    var ready = new CountDownLatch(workers);
    var start = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(workers);
    try {
      var tasks = new ArrayList<Future<Long>>();
      for (int i = 0; i < workers; i++) {
        tasks.add(
            pool.submit(
                () -> {
                  ready.countDown();
                  if (!start.await(10, TimeUnit.SECONDS)) throw new TimeoutException();
                  return directMessaging.startForTenant(roomId, tenant.getId());
                }));
      }
      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      start.countDown();
      var ids = new HashSet<Long>();
      for (var task : tasks) ids.add(task.get(20, TimeUnit.SECONDS));
      assertThat(ids).hasSize(1);
      assertThat(directConversations.countByRoomIdAndTenantId(roomId, tenant.getId())).isEqualTo(1);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void directMessagesValidateLengthTrackUnreadAndRenderTextSafely() throws Exception {
    Long conversationId = directMessaging.startForTenant(roomId, tenant.getId());
    assertThatThrownBy(() -> directMessaging.send(conversationId, tenant.getId(), " \n\t "))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> directMessaging.send(conversationId, tenant.getId(), "x".repeat(2001)))
        .isInstanceOf(BusinessException.class);
    directMessaging.send(conversationId, tenant.getId(), "x".repeat(2000));
    var boundary = directMessages.findFirstByConversationIdOrderByIdDesc(conversationId).orElseThrow();
    assertThat(boundary.getBody()).hasSize(2000);
    directMessaging.markRead(conversationId, owner.getId(), boundary.getId());

    String unsafeLookingText = "<script>alert('x')</script>";
    directMessaging.send(conversationId, tenant.getId(), unsafeLookingText);
    var sent = directMessages.findFirstByConversationIdOrderByIdDesc(conversationId).orElseThrow();
    assertThat(directMessaging.landlordInbox(owner.getId()).getFirst().unreadCount()).isEqualTo(1);
    assertThat(directMessaging.inbox(tenant.getId()).getFirst().unreadCount()).isZero();
    directMessaging.markRead(conversationId, owner.getId(), sent.getId());
    assertThat(directMessaging.landlordInbox(owner.getId()).getFirst().unreadCount()).isZero();
    directMessaging.send(conversationId, owner.getId(), "Tôi sẽ phản hồi sớm.");
    var reply = directMessages.findFirstByConversationIdOrderByIdDesc(conversationId).orElseThrow();
    assertThat(directMessaging.inbox(tenant.getId()).getFirst().unreadCount()).isEqualTo(1);
    directMessaging.markRead(conversationId, tenant.getId(), reply.getId());
    assertThat(directMessaging.inbox(tenant.getId()).getFirst().unreadCount()).isZero();

    mvc.perform(
            get("/messages/" + conversationId)
                .with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("&lt;script&gt;alert")))
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("<script>alert"))));

    mvc.perform(
            post("/messages/" + conversationId + "/read")
                .with(user(owner.getEmail()).roles("LANDLORD")))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/messages/" + conversationId + "/send")
                .with(user(tenant.getEmail()).roles("TENANT"))
                .param("body", "Thiếu CSRF"))
        .andExpect(status().isForbidden());
  }

  @Test
  void directMessageStartAndSendRequireCsrfAndLogin() throws Exception {
    mvc.perform(get("/rooms/" + roomId))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Đăng nhập để nhắn tin")));
    mvc.perform(get("/rooms/" + roomId).with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Nhắn tin cho chủ trọ")));
    mvc.perform(post("/messages/rooms/" + roomId).with(user(tenant.getEmail()).roles("TENANT")))
        .andExpect(status().isForbidden());
    mvc.perform(post("/messages/rooms/" + roomId).with(csrf()))
        .andExpect(status().is3xxRedirection());
    mvc.perform(
            post("/messages/rooms/" + roomId)
                .with(user(tenant.getEmail()).roles("TENANT"))
                .with(csrf()))
        .andExpect(status().is3xxRedirection());
    assertThat(directConversations.countByRoomIdAndTenantId(roomId, tenant.getId())).isEqualTo(1);
    Long conversationId = directConversations.findByRoomIdAndTenantId(roomId, tenant.getId()).orElseThrow().getId();
    mvc.perform(
            post("/messages/" + conversationId + "/send")
                .with(user(tenant.getEmail()).roles("TENANT"))
                .with(csrf())
                .param("body", "Tin gửi qua biểu mẫu")
                .param("senderId", owner.getId().toString()))
        .andExpect(status().is3xxRedirection());
    var saved = directMessages.findFirstByConversationIdOrderByIdDesc(conversationId).orElseThrow();
    assertThat(saved.getSender().getId()).isEqualTo(tenant.getId());
  }

  @Test
  void directMessagesApplyPerAccountSpamLimit() {
    Long conversationId = directMessaging.startForTenant(roomId, tenant.getId());
    for (int i = 0; i < 10; i++) directMessaging.send(conversationId, tenant.getId(), "Tin " + i);
    assertThatThrownBy(() -> directMessaging.send(conversationId, tenant.getId(), "Tin vượt giới hạn"))
        .isInstanceOf(BusinessException.class)
        .satisfies(
            error ->
                assertThat(((BusinessException) error).getStatus())
                    .isEqualTo(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS));
  }
}
