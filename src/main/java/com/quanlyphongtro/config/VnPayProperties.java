package com.quanlyphongtro.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.vnpay")
public class VnPayProperties {
  private boolean enabled;
  private String tmnCode = "";
  private String hashSecret = "";
}
