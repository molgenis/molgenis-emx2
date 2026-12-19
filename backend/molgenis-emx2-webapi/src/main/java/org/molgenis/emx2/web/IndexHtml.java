package org.molgenis.emx2.web;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the base path in the URLs of a served index.html: './' becomes the folder of the app, a
 * leading '/' in an attribute or '/apps/' in a quoted string gets the base path in front. Other
 * relative URLs, such as theme.css, stay.
 */
final class IndexHtml {

  private static final Pattern URL =
      Pattern.compile(
          "(?<attr>(?:src|href|action)=[\"'])(?<attrUrl>\\./|/(?!/))"
              + "|(?<quote>[\"'])(?<strUrl>\\./|/(?=apps/))");
  private static final Pattern HEAD = Pattern.compile("<head[^>]*>", Pattern.CASE_INSENSITIVE);

  private IndexHtml() {
    // no instances
  }

  static String fill(String html, String basePath, String app) {
    String appFolder = basePath + "/apps/" + app + "/";
    Matcher matcher = URL.matcher(html);
    String filled =
        matcher.replaceAll(
            match -> {
              boolean isAttribute = match.group("attr") != null;
              String prefix = isAttribute ? match.group("attr") : match.group("quote");
              String url = isAttribute ? match.group("attrUrl") : match.group("strUrl");
              String replacement = "./".equals(url) ? appFolder : basePath + "/";
              return Matcher.quoteReplacement(prefix + replacement);
            });
    String script = "<script>window.MOLGENIS_BASE_PATH=\"" + basePath + "\";</script>";
    Matcher head = HEAD.matcher(filled);
    if (head.find()) {
      return filled.substring(0, head.end()) + script + filled.substring(head.end());
    }
    return script + filled;
  }
}
