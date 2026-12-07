package com.quanlyphongtro.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class GeocodingService {
  private final String endpoint;
  private final String apiKey;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
  private final JsonMapper json = JsonMapper.builder().build();

  public GeocodingService(
      @Value("${app.geocoding.endpoint}") String endpoint,
      @Value("${app.geocoding.api-key:}") String apiKey) {
    this.endpoint = endpoint;
    this.apiKey = apiKey;
  }

  public record Place(String label, BigDecimal latitude, BigDecimal longitude) {}

  public boolean isConfigured() { return !apiKey.isBlank(); }

  public List<Place> search(String query) {
    String text = query == null ? "" : query.trim();
    if (text.length() < 3 || text.length() > 200)
      throw new GeocodingException("Nhập địa điểm từ 3 đến 200 ký tự để tìm.");
    if (apiKey.isBlank())
      throw new GeocodingException("Dịch vụ tìm địa điểm chưa được cấu hình. Hãy thử lại sau.");
    try {
      URI uri = UriComponentsBuilder.fromUriString(endpoint)
          .queryParam("text", text)
          .queryParam("apiKey", apiKey)
          .build().encode().toUri();
      var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
          .header("Accept", "application/json").GET().build();
      var response = http.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() < 200 || response.statusCode() >= 300)
        throw new IOException("Geocoding provider returned HTTP " + response.statusCode());
      JsonNode root = json.readTree(response.body());
      JsonNode features = root.isArray() ? root : root.path("features");
      List<Place> places = new ArrayList<>();
      if (features != null && features.isArray()) {
        for (JsonNode feature : features) {
          JsonNode props = feature.has("properties") ? feature.path("properties") : feature;
          if (!props.hasNonNull("lat") || !props.hasNonNull("lon")) continue;
          String label = props.path("formatted").asText("").trim();
          if (!label.isBlank())
            places.add(new Place(label, props.path("lat").decimalValue(), props.path("lon").decimalValue()));
          if (places.size() == 5) break;
        }
      }
      return places;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GeocodingException("Yêu cầu tìm địa điểm đã bị gián đoạn. Vui lòng thử lại.");
    } catch (Exception e) {
      throw new GeocodingException("Không kết nối được dịch vụ tìm địa điểm. Vui lòng thử lại.");
    }
  }

  public static class GeocodingException extends RuntimeException {
    public GeocodingException(String message) { super(message); }
  }
}
