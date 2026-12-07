package com.quanlyphongtro.controller;

import com.quanlyphongtro.dto.Forms;
import com.quanlyphongtro.service.*;
import java.math.BigDecimal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;

@Controller
@RequiredArgsConstructor
public class PublicController {
  private final RoomQueryService rooms;
  private final TenantService tenants;
  private final AuthService auth;
  private final ImageService images;
  private final GeocodingService geocoding;

  @GetMapping("/rooms")
  String search(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String province,
      @RequestParam(required = false) String ward,
      @RequestParam(required = false) BigDecimal min,
      @RequestParam(required = false) BigDecimal max,
      @RequestParam(required = false) BigDecimal minArea,
      @RequestParam(required = false) BigDecimal maxArea,
      @RequestParam(required = false) Long category,
      @RequestParam(required = false) List<Long> amenityIds,
      @RequestParam(defaultValue = "newest") String order,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(required = false) BigDecimal centerLat,
      @RequestParam(required = false) BigDecimal centerLon,
      @RequestParam(required = false) BigDecimal radiusKm,
      @RequestParam(required = false) String locationLabel,
      @RequestParam(defaultValue = "false") boolean locationConfirmed,
      Model m) {
    m.addAttribute(
        "page",
        rooms.search(
            q, province, ward, min, max, minArea, maxArea, category, amenityIds, order, page,
            centerLat, centerLon, radiusKm, locationLabel, locationConfirmed));
    m.addAttribute("geocodingEnabled", geocoding.isConfigured());
    return "rooms/search";
  }

  @GetMapping("/api/geocoding/locations")
  @ResponseBody
  ResponseEntity<?> locations(@RequestParam String q) {
    try {
      return ResponseEntity.ok(geocoding.search(q));
    } catch (GeocodingService.GeocodingException e) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("error", e.getMessage()));
    }
  }

  @GetMapping("/rooms/{id}")
  String room(@PathVariable Long id, Authentication a, Model m) {
    var r = rooms.detail(id, a == null ? null : auth.current(a).getId());
    m.addAttribute("room", r);
    var reviews = tenants.publicReviews(id);
    m.addAttribute("reviews", reviews);
    m.addAttribute("average", reviews.stream().mapToInt(v -> v.rating()).average().orElse(0));
    m.addAttribute("requestForm", new Forms.Request());
    return "rooms/detail";
  }

  @GetMapping("/images/{id}")
  ResponseEntity<Resource> image(@PathVariable Long id, Authentication a) {
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .header(HttpHeaders.CACHE_CONTROL, "no-store")
        .header("X-Content-Type-Options", "nosniff")
        .body(images.get(id, a == null ? null : a.getName()));
  }
}
