package io.openaev.xtmhub.config;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@Data
public class XtmHubConfig {

  @NotNull
  @Value("${openbas.xtm.hub.enable:${openaev.xtm.hub.enable:#{null}}}")
  private Boolean enable;

  @JsonProperty("url")
  @Value("${openbas.xtm.hub.url:${openaev.xtm.hub.url:#{null}}}")
  private String url;

  @JsonProperty("override_api_url")
  @Value("${openbas.xtm.hub.override-api-url:${openaev.xtm.hub.override-api-url:#{null}}}")
  private String override_api_url;

  @JsonProperty("connectivity-email-enable")
  @Value("${openaev.xtm.hub.connectivity-email-enable:true}")
  private Boolean connectivityEmailEnable;

  // TEMP: hardcoded because the feature environment overrides the property. Revert before merge.
  private static final String TEMP_HUB_URL = "https://dev-pr-4591.hub.staging.filigran.io";

  // TEMP: see TEMP_HUB_URL.
  public String getUrl() {
    return TEMP_HUB_URL;
  }

  // TEMP: the override is ignored too, the backend must reach the same Hub as the browser.
  public String getApiUrl() {
    return TEMP_HUB_URL;
  }
}
