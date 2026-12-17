package org.molgenis.emx2.web;

import static java.util.Objects.requireNonNull;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.pac4j.core.context.WebContext;
import org.pac4j.core.http.url.UrlResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Completes relative OIDC urls, such as the callback url, with the configured base url whose host
 * is the host of the request.
 *
 * <p>One backend can serve several hosts, for example emx2.example.org and the catalogue on
 * catalogue.example.org. The OIDC callback must arrive on the host where the sign in started: the
 * sign in state and, afterwards, the session cookie belong to that host. Only configured base urls
 * are used, so a forged Host header cannot choose where the identity provider sends the user; a
 * request for any other host gets the first base url.
 */
public class CallbackHostUrlResolver implements UrlResolver {

  private static final Logger logger = LoggerFactory.getLogger(CallbackHostUrlResolver.class);

  private final List<URI> baseUrls = new ArrayList<>();

  /**
   * @param baseUrls comma separated absolute base urls, e.g. {@code
   *     https://emx2.example.org,https://catalogue.example.org}
   */
  public CallbackHostUrlResolver(String baseUrls) {
    for (String baseUrl : requireNonNull(baseUrls).split(",")) {
      addBaseUrl(baseUrl.trim());
    }
    if (this.baseUrls.isEmpty()) {
      logger.warn("No valid OIDC callback url in [{}], OIDC sign in will fail.", baseUrls);
    }
  }

  private void addBaseUrl(String baseUrl) {
    if (baseUrl.isEmpty()) {
      return;
    }
    try {
      URI url = URI.create(baseUrl.replaceAll("/+$", ""));
      if (url.getScheme() == null || url.getHost() == null) {
        logger.warn("Ignored OIDC callback url [{}]: it is not an absolute url.", baseUrl);
        return;
      }
      baseUrls.add(url);
    } catch (IllegalArgumentException e) {
      logger.warn("Ignored OIDC callback url [{}]: {}", baseUrl, e.getMessage());
    }
  }

  @Override
  public String compute(String url, WebContext context) {
    if (url == null || url.startsWith("http://") || url.startsWith("https://")) {
      return url;
    }
    String host = context == null ? null : context.getServerName();
    return baseUrlFor(host) + (url.startsWith("/") ? url : "/" + url);
  }

  /**
   * The configured base url for {@code host}, the first one if no base url has that host, or an
   * empty string if none is configured.
   */
  public String baseUrlFor(String host) {
    return baseUrls.stream()
        .filter(url -> url.getHost().equalsIgnoreCase(host))
        .findFirst()
        .or(() -> baseUrls.stream().findFirst())
        .map(URI::toString)
        .orElse("");
  }
}
