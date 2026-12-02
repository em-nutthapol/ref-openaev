package io.openaev.security;

import io.openaev.config.OpenAEVConfig;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.util.StringUtils;

/**
 * Decides whether an address saved before an SSO sign-in may be used as the return address once the
 * sign-in completes.
 *
 * <p>Only addresses on the platform itself are accepted: a path relative to the current host, or an
 * absolute http(s) address whose origin (scheme, host, port) is the origin of the current request
 * or of the configured base URL or frontend URL. Anything else falls back to the default target of
 * the handler.
 */
public final class SsoReturnUrlPolicy {

  private SsoReturnUrlPolicy() {}

  public static boolean isAllowed(
      final String target, final HttpServletRequest request, final OpenAEVConfig config) {
    if (!StringUtils.hasText(target) || hasForbiddenCharacters(target)) {
      return false;
    }
    final URI uri;
    try {
      uri = new URI(target);
    } catch (URISyntaxException e) {
      return false;
    }
    if (uri.getScheme() == null && uri.getRawAuthority() == null) {
      return target.startsWith("/") && !target.startsWith("//");
    }
    String origin = originOf(uri);
    return origin != null && platformOrigins(request, config).contains(origin);
  }

  private static boolean hasForbiddenCharacters(final String target) {
    for (int i = 0; i < target.length(); i++) {
      char c = target.charAt(i);
      if (c == '\\' || Character.isISOControl(c) || Character.isWhitespace(c)) {
        return true;
      }
    }
    return false;
  }

  private static List<String> platformOrigins(
      final HttpServletRequest request, final OpenAEVConfig config) {
    List<String> origins = new ArrayList<>();
    if (request != null) {
      origins.add(origin(request.getScheme(), request.getServerName(), request.getServerPort()));
    }
    if (config != null) {
      origins.add(originOf(config.getBaseUrl()));
      origins.add(originOf(config.getFrontendUrl()));
    }
    return origins.stream().filter(Objects::nonNull).toList();
  }

  private static String originOf(final String url) {
    if (!StringUtils.hasText(url)) {
      return null;
    }
    try {
      return originOf(new URI(url.trim()));
    } catch (URISyntaxException e) {
      return null;
    }
  }

  private static String originOf(final URI uri) {
    if (uri.getHost() == null || uri.getRawUserInfo() != null) {
      return null;
    }
    return origin(uri.getScheme(), uri.getHost(), uri.getPort());
  }

  private static String origin(final String scheme, final String host, final int port) {
    if (scheme == null || host == null) {
      return null;
    }
    String normalizedScheme = scheme.toLowerCase(Locale.ROOT);
    if (!"http".equals(normalizedScheme) && !"https".equals(normalizedScheme)) {
      return null;
    }
    int effectivePort = port > 0 ? port : ("https".equals(normalizedScheme) ? 443 : 80);
    return normalizedScheme + "://" + host.toLowerCase(Locale.ROOT) + ":" + effectivePort;
  }
}
