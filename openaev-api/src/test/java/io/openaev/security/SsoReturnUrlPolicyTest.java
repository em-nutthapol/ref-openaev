package io.openaev.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.openaev.config.OpenAEVConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class SsoReturnUrlPolicyTest {

  private static MockHttpServletRequest request() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login/oauth2/code/sso");
    request.setScheme("https");
    request.setServerName("platform.internal");
    request.setServerPort(443);
    return request;
  }

  private static OpenAEVConfig config(String baseUrl, String frontendUrl) {
    OpenAEVConfig config = new OpenAEVConfig();
    config.setBaseUrl(baseUrl);
    config.setFrontendUrl(frontendUrl);
    return config;
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/admin/simulations",
        "/",
        "https://platform.internal/admin/simulations",
        "https://PLATFORM.internal:443/admin",
        "https://openaev.example.com/dashboard?tab=1",
        "http://localhost:3001/admin"
      })
  @DisplayName("Return address on the platform origin is accepted")
  void isAllowed_returnsTrue_forPlatformOrigin(String target) {
    assertThat(
            SsoReturnUrlPolicy.isAllowed(
                target, request(), config("https://openaev.example.com/", "http://localhost:3001")))
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://other.example.org/page",
        "http://platform.internal/admin",
        "https://platform.internal:8443/admin",
        "https://openaev.example.com.other.example.org/",
        "https://user@other.example.org/",
        "//other.example.org/page",
        "///other.example.org/page",
        "////other.example.org/page",
        "/\\other.example.org",
        "mailto:team@example.org",
        "ftp://platform.internal/file",
        "relative/path",
        " https://other.example.org/",
        ""
      })
  @DisplayName("Return address outside the platform origin is refused")
  void isAllowed_returnsFalse_forOtherOrigins(String target) {
    assertThat(
            SsoReturnUrlPolicy.isAllowed(
                target, request(), config("https://openaev.example.com", null)))
        .isFalse();
  }

  @Test
  void isAllowed_returnsFalse_whenTargetIsNull() {
    assertThat(SsoReturnUrlPolicy.isAllowed(null, request(), null)).isFalse();
  }

  @Test
  void isAllowed_usesRequestOrigin_whenNoUrlIsConfigured() {
    assertThat(
            SsoReturnUrlPolicy.isAllowed(
                "https://platform.internal/admin", request(), config(null, null)))
        .isTrue();
    assertThat(
            SsoReturnUrlPolicy.isAllowed(
                "https://openaev.example.com/admin", request(), config(null, null)))
        .isFalse();
  }
}
