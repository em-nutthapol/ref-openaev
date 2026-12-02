package io.openaev.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.openaev.config.OpenAEVConfig;
import io.openaev.config.SessionManager;
import io.openaev.service.user_events.UserEventService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;

class SsoRefererAuthenticationHandlersTest {

  private static final String PLATFORM_PAGE = "https://openaev.example.com/admin/simulations";
  private static final String OTHER_SITE_PAGE = "https://other.example.org/page";

  private static OpenAEVConfig config() {
    OpenAEVConfig config = new OpenAEVConfig();
    config.setBaseUrl("https://openaev.example.com");
    return config;
  }

  private static MockHttpServletRequest callbackWithSavedReturnAddress(String returnAddress) {
    MockHttpSession session = new MockHttpSession();
    MockHttpServletRequest original = new MockHttpServletRequest("GET", "/api/me");
    original.setSession(session);
    original.addHeader("Referer", returnAddress);
    new HttpSessionRequestCache().saveRequest(original, new MockHttpServletResponse());
    MockHttpServletRequest callback = new MockHttpServletRequest("GET", "/login/oauth2/code/sso");
    callback.setSession(session);
    return callback;
  }

  private static String afterSuccess(String returnAddress) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    new SsoRefererAuthenticationSuccessHandler(null, mock(SessionManager.class), config())
        .onAuthenticationSuccess(
            callbackWithSavedReturnAddress(returnAddress),
            response,
            new TestingAuthenticationToken("user", "credentials"));
    return response.getRedirectedUrl();
  }

  private static MockHttpServletResponse afterFailure(String returnAddress) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    new SsoRefererAuthenticationFailureHandler(mock(UserEventService.class), null, config())
        .onAuthenticationFailure(
            callbackWithSavedReturnAddress(returnAddress),
            response,
            new BadCredentialsException("denied"));
    return response;
  }

  @Test
  void onAuthenticationSuccess_redirectsToSavedAddress_whenOnPlatformOrigin() throws Exception {
    assertThat(afterSuccess(PLATFORM_PAGE)).isEqualTo(PLATFORM_PAGE);
  }

  @Test
  void onAuthenticationSuccess_redirectsToDefaultUrl_whenSavedAddressIsOnAnotherOrigin()
      throws Exception {
    assertThat(afterSuccess(OTHER_SITE_PAGE)).isEqualTo("/");
  }

  @Test
  void onAuthenticationFailure_redirectsToSavedAddress_whenOnPlatformOrigin() throws Exception {
    assertThat(afterFailure(PLATFORM_PAGE).getRedirectedUrl())
        .isEqualTo(PLATFORM_PAGE + "?error=denied");
  }

  @Test
  void onAuthenticationFailure_doesNotRedirect_whenSavedAddressIsOnAnotherOrigin()
      throws Exception {
    MockHttpServletResponse response = afterFailure(OTHER_SITE_PAGE);
    assertThat(response.getRedirectedUrl()).isNull();
    assertThat(response.getStatus()).isEqualTo(401);
  }
}
