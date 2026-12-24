package org.molgenis.emx2.web;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the base path in the URLs of a served index.html: './' becomes the folder of the served
 * file, a leading '/' in an attribute or '/apps/' in a quoted string gets the base path in front.
 * Other relative URLs stay, and so do theme.css, graphql and api/, which belong to the schema, and
 * './' in a link, a form or before '#', '?' or '../', which points to the page itself.
 */
final class IndexHtml {

  private static final Pattern URL =
      Pattern.compile(
          "(?<page><(?:a|form)\\s[^>]*?(?:href|action)=[\"']\\./)"
              + "|(?<attr>(?:src|href|action)=[\"'])(?<attrUrl>/(?!/))"
              + "|(?<quote>[\"'])(?<strUrl>\\./(?!theme\\.css|graphql[\"'?]|api/|[#?\"']|\\.\\./)"
              + "|/(?=apps/))",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern HEAD =
      Pattern.compile("<head(?=[\\s>/])[^>]*>", Pattern.CASE_INSENSITIVE);
  private static final Pattern DOCTYPE =
      Pattern.compile("<!doctype[^>]*>", Pattern.CASE_INSENSITIVE);

  private IndexHtml() {
    // no instances
  }

  /**
   * @param folder URL folder of the served file below the base path, such as /apps/tables/
   */
  static String fill(String html, String basePath, String folder) {
    String filled =
        URL.matcher(html)
            .replaceAll(
                match -> {
                  if (match.group("page") != null) {
                    return Matcher.quoteReplacement(match.group());
                  }
                  boolean isAttribute = match.group("attr") != null;
                  String prefix = isAttribute ? match.group("attr") : match.group("quote");
                  String url = isAttribute ? match.group("attrUrl") : match.group("strUrl");
                  String replacement = "./".equals(url) ? basePath + folder : basePath + "/";
                  return Matcher.quoteReplacement(prefix + replacement);
                });
    String script = "<script>window.MOLGENIS_BASE_PATH=\"" + basePath + "\";</script>";
    Matcher insertAfter = HEAD.matcher(filled);
    if (!insertAfter.find()) {
      insertAfter = DOCTYPE.matcher(filled);
    }
    if (insertAfter.find(0)) {
      return filled.substring(0, insertAfter.end()) + script + filled.substring(insertAfter.end());
    }
    return script + filled;
  }
}
