package org.molgenis.emx2.utils;

import static org.molgenis.emx2.Constants.MOLGENIS_SERVICE_URL;

import java.net.URI;
import java.util.regex.Pattern;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;

public final class BasePath {

  public static final String PLACEHOLDER = "{basePath}";

  private static final Pattern PART = Pattern.compile("[A-Za-z0-9._-]+");
  private static final Pattern DOTS_ONLY = Pattern.compile("\\.+");

  private BasePath() {
    // no instances
  }

  /**
   * The path of MOLGENIS_SERVICE_URL without trailing slash, or empty for the root and for a value
   * without scheme and host.
   *
   * @throws MolgenisException if a part of the path holds characters outside letters, digits, '.',
   *     '_' and '-'
   */
  public static String get() {
    String value = serviceUrl();
    if (value == null) {
      return "";
    }
    URI uri = parse(value);
    String path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
    for (String part : path.isEmpty() ? new String[0] : path.substring(1).split("/", -1)) {
      if (!PART.matcher(part).matches() || DOTS_ONLY.matcher(part).matches()) {
        throw new MolgenisException(
            "Invalid MOLGENIS_SERVICE_URL '%s': each part of the path may only hold letters, digits, '.', '_' and '-'"
                .formatted(value));
      }
    }
    return path;
  }

  /** Replaces {basePath} in a stored link with {@link #get()}, so with nothing at the root. */
  public static String fillIn(String link) {
    return link.replace(PLACEHOLDER, get());
  }

  /**
   * MOLGENIS_SERVICE_URL when it has a scheme and a host, otherwise null.
   *
   * @throws MolgenisException if the value is not a valid URL
   */
  public static String serviceUrl() {
    String value =
        (String) EnvironmentProperty.getParameter(MOLGENIS_SERVICE_URL, null, ColumnType.STRING);
    if (value == null) {
      return null;
    }
    URI uri = parse(value);
    return uri.getScheme() == null || uri.getHost() == null ? null : value;
  }

  private static URI parse(String value) {
    try {
      return new URI(value);
    } catch (Exception e) {
      throw new MolgenisException(
          "Invalid MOLGENIS_SERVICE_URL '%s': the value is not a valid URL".formatted(value));
    }
  }
}
