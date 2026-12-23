package com.quanlyphongtro.service;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.dto.Views.*;
import com.quanlyphongtro.entity.*;
import com.quanlyphongtro.enums.*;
import com.quanlyphongtro.repository.*;
import jakarta.persistence.criteria.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RoomQueryService {
  private final ListingRepository listings;
  private final RoomRepository rooms;
  private final RoomAmenityRepository amenities;
  private final ViewMapper mapper;
  private final AccessService access;

  public Page<RoomCard> search(
      String q,
      String province,
      String ward,
      BigDecimal min,
      BigDecimal max,
      BigDecimal minArea,
      BigDecimal maxArea,
      Long category,
      List<Long> amenityIds,
      String order,
      int page) {
    return search(
        q, province, ward, min, max, minArea, maxArea, category, amenityIds, order, page,
        null, null, null, null, false);
  }

  public Page<RoomCard> search(
      String q,
      String province,
      String ward,
      BigDecimal min,
      BigDecimal max,
      BigDecimal minArea,
      BigDecimal maxArea,
      Long category,
      List<Long> amenityIds,
      String order,
      int page,
      BigDecimal centerLatitude,
      BigDecimal centerLongitude,
      BigDecimal radiusKm,
      String locationLabel,
      boolean locationConfirmed) {
    boolean radiusSearch = radiusKm != null;
    boolean hasLocation = centerLatitude != null || centerLongitude != null
        || locationLabel != null || locationConfirmed;
    if (!radiusSearch && hasLocation)
      throw new com.quanlyphongtro.exception.BusinessException(
          "Hãy nhập bán kính từ 1 đến 200 km để lọc quanh địa điểm đã chọn.");
    if (radiusSearch && (centerLatitude == null || centerLongitude == null
        || locationLabel == null || locationLabel.isBlank() || locationLabel.length() > 300
        || !locationConfirmed))
      throw new com.quanlyphongtro.exception.BusinessException(
          "Hãy chọn và xác nhận một địa điểm từ danh sách gợi ý trước khi tìm theo bán kính.");
    if (radiusSearch
        && (radiusKm.compareTo(BigDecimal.ONE) < 0 || radiusKm.compareTo(BigDecimal.valueOf(200)) > 0
            || centerLatitude == null || centerLongitude == null
            || centerLatitude.compareTo(BigDecimal.valueOf(-90)) < 0
            || centerLatitude.compareTo(BigDecimal.valueOf(90)) > 0
            || centerLongitude.compareTo(BigDecimal.valueOf(-180)) < 0
            || centerLongitude.compareTo(BigDecimal.valueOf(180)) > 0))
      throw new com.quanlyphongtro.exception.BusinessException(
          "Địa điểm hoặc bán kính không hợp lệ. Bán kính phải từ 1 đến 200 km.");
    if (page < 0
        || page > 10000
        || min != null && min.signum() < 0
        || max != null && max.signum() < 0
        || min != null && max != null && min.compareTo(max) > 0
        || minArea != null && minArea.signum() < 0
        || maxArea != null && maxArea.signum() < 0
        || minArea != null && maxArea != null && minArea.compareTo(maxArea) > 0)
      throw new com.quanlyphongtro.exception.BusinessException(
          "Khoảng lọc hoặc trang không hợp lệ.");
    String field =
        switch (order == null ? "newest" : order) {
          case "priceAsc", "priceDesc" -> "monthlyRent";
          case "area" -> "room.area";
          case "newest" -> "createdAt";
          case "nearest" -> {
            if (!radiusSearch)
              throw new com.quanlyphongtro.exception.BusinessException(
                  "Chọn địa điểm và bán kính để sắp xếp theo khoảng cách.");
            yield "createdAt";
          }
          default ->
              throw new com.quanlyphongtro.exception.BusinessException("Sắp xếp không hợp lệ.");
        };
    Sort.Direction dir = "priceAsc".equals(order) ? Sort.Direction.ASC : Sort.Direction.DESC;
    boolean promoted = "createdAt".equals(field) && !"nearest".equals(order);
    var now = java.time.Instant.now();
    Specification<Listing> spec =
        (l, query, cb) -> {
          var r = l.join("room");
          var owner = r.join("landlord");
          List<Predicate> p = new ArrayList<>();
          p.add(cb.equal(l.get("moderationStatus"), ListingStatus.APPROVED));
          p.add(cb.isTrue(l.get("visible")));
          p.add(cb.equal(r.get("status"), RoomStatus.AVAILABLE));
          p.add(cb.equal(owner.get("status"), AccountStatus.ACTIVE));
          if (q != null && !q.isBlank()) {
            String like =
                "%"
                    + q.trim()
                        .toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")
                    + "%";
            p.add(
                cb.or(
                    cb.like(cb.lower(l.get("title")), like, '\\'),
                    cb.like(cb.lower(r.get("addressLine")), like, '\\')));
          }
          if (province != null && !province.isBlank())
            p.add(cb.equal(cb.lower(r.get("province")), province.trim().toLowerCase(Locale.ROOT)));
          if (ward != null && !ward.isBlank())
            p.add(cb.equal(cb.lower(r.get("ward")), ward.trim().toLowerCase(Locale.ROOT)));
          if (min != null) p.add(cb.ge(l.get("monthlyRent"), min));
          if (max != null) p.add(cb.le(l.get("monthlyRent"), max));
          if (minArea != null) p.add(cb.ge(r.get("area"), minArea));
          if (maxArea != null) p.add(cb.le(r.get("area"), maxArea));
          if (category != null) p.add(cb.equal(r.get("category").get("id"), category));
          if (amenityIds != null)
            for (Long aid : new HashSet<>(amenityIds)) {
              var sub = query.subquery(Long.class);
              var ra = sub.from(RoomAmenity.class);
              sub.select(ra.get("id"))
                  .where(cb.equal(ra.get("room"), r), cb.equal(ra.get("amenity").get("id"), aid));
              p.add(cb.exists(sub));
            }
          if (promoted && !radiusSearch && query.getResultType() != Long.class) {
            var ad = r.join("promotion", JoinType.LEFT);
            var priority = cb.<Integer>selectCase()
                .when(cb.greaterThan(ad.get("premiumUntil"), now), 3)
                .when(cb.greaterThan(ad.get("vipUntil"), now), 2)
                .otherwise(0);
            query.orderBy(cb.desc(priority), cb.desc(cb.coalesce(ad.get("bumpedAt"), l.get("createdAt"))),
                cb.asc(l.get("id")));
          }
          return cb.and(p.toArray(Predicate[]::new));
        };
    if (!radiusSearch)
      return listings
          .findAll(spec, PageRequest.of(page, 12, promoted ? Sort.unsorted() : Sort.by(dir, field).and(Sort.by("id"))))
          .map(mapper::card);

    var matched = listings.findAll(spec).stream()
        .filter(l -> l.getRoom().getLatitude() != null && l.getRoom().getLongitude() != null)
        .map(l -> new LocatedListing(l, distanceKm(
            centerLatitude, centerLongitude, l.getRoom().getLatitude(), l.getRoom().getLongitude())))
        .filter(v -> v.distanceKm().compareTo(radiusKm) <= 0)
        .sorted((a, b) -> {
          int cmp;
          if ("nearest".equals(order)) cmp = a.distanceKm().compareTo(b.distanceKm());
          else if ("priceAsc".equals(order)) cmp = a.listing().getMonthlyRent().compareTo(b.listing().getMonthlyRent());
          else if ("priceDesc".equals(order)) cmp = b.listing().getMonthlyRent().compareTo(a.listing().getMonthlyRent());
          else if ("area".equals(order)) cmp = b.listing().getRoom().getArea().compareTo(a.listing().getRoom().getArea());
          else {
            var first = a.listing().getRoom().getPromotion();
            var second = b.listing().getRoom().getPromotion();
            int x = first == null ? 0 : first.rank(now);
            int y = second == null ? 0 : second.rank(now);
            cmp = Integer.compare(y < 2 ? 0 : y, x < 2 ? 0 : x);
            if (cmp == 0) cmp = (second != null && second.getBumpedAt() != null
                ? second.getBumpedAt() : b.listing().getCreatedAt()).compareTo(
                    first != null && first.getBumpedAt() != null ? first.getBumpedAt() : a.listing().getCreatedAt());
          }
          return cmp != 0 ? cmp : a.listing().getId().compareTo(b.listing().getId());
        }).toList();
    int from = Math.min(page * 12, matched.size());
    int to = Math.min(from + 12, matched.size());
    var content = matched.subList(from, to).stream().map(v -> mapper.card(v.listing())).toList();
    return new PageImpl<>(content, PageRequest.of(page, 12), matched.size());
  }

  private record LocatedListing(Listing listing, BigDecimal distanceKm) {}

  /** Haversine distance using the mean Earth radius in kilometers. */
  public static BigDecimal distanceKm(BigDecimal lat1, BigDecimal lon1, BigDecimal lat2, BigDecimal lon2) {
    double p1 = Math.toRadians(lat1.doubleValue()), p2 = Math.toRadians(lat2.doubleValue());
    double dLat = p2 - p1, dLon = Math.toRadians(lon2.doubleValue() - lon1.doubleValue());
    double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
        + Math.cos(p1) * Math.cos(p2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    a = Math.max(0, Math.min(1, a));
    double km = 6371.0088 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    return BigDecimal.valueOf(km).setScale(9, RoundingMode.HALF_UP);
  }

  public RoomCard detail(Long roomId, Long viewerId) {
    var l = listings.findByRoomId(roomId).orElseThrow(AccessService::missing);
    if (!AccessService.publicRoom(l)) {
      if (viewerId == null) throw AccessService.missing();
      var r = l.getRoom();
      boolean allowed = r.getLandlord().getId().equals(viewerId);
      if (!allowed)
        try {
          access.role(viewerId, Role.ADMIN);
          allowed = true;
        } catch (RuntimeException e) {
        }
      if (!allowed) throw AccessService.missing();
    }
    return mapper.card(l);
  }

  public List<RoomCard> owned(Long id) {
    access.role(id, Role.LANDLORD);
    return listings.findByRoomLandlordIdOrderByCreatedAtDesc(id).stream()
        .map(mapper::card)
        .toList();
  }

  public Forms.RoomForm edit(Long roomId, Long owner) {
    var l = listings.findByRoomId(roomId).orElseThrow(AccessService::missing);
    var r = l.getRoom();
    access.owner(r, owner);
    var f = new Forms.RoomForm();
    f.setRoomId(r.getId());
    f.setVersion(l.getVersion());
    f.setRoomVersion(r.getVersion());
    f.setCategoryId(r.getCategory().getId());
    f.setCode(r.getCode());
    f.setProvince(r.getProvince());
    f.setWard(r.getWard());
    f.setAddressLine(r.getAddressLine());
    f.setLatitude(r.getLatitude());
    f.setLongitude(r.getLongitude());
    f.setArea(r.getArea());
    f.setMaxOccupants(r.getMaxOccupants());
    f.setTitle(l.getTitle());
    f.setDescription(l.getDescription());
    f.setMonthlyRent(l.getMonthlyRent());
    f.setDeposit(l.getDeposit());
    f.setTerms(l.getTerms());
    f.setElectricityUnitPrice(l.getElectricityUnitPrice());
    f.setWaterUnitPrice(l.getWaterUnitPrice());
    f.setWaterBillingMethod(l.getWaterBillingMethod());
    f.setServiceFee(l.getServiceFee());
    f.setAvailableFrom(l.getAvailableFrom());
    f.setAmenityIds(
        amenities.findByRoomId(roomId).stream().map(a -> a.getAmenity().getId()).toList());
    return f;
  }
}
