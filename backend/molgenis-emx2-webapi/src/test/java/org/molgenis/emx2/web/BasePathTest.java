package org.molgenis.emx2.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.MOLGENIS_SERVICE_URL;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.utils.BasePath;
import uk.org.webcompere.systemstubs.environment.EnvironmentVariables;

class BasePathTest {

  static Stream<Arguments> servicePaths() {
    return Stream.of(
        Arguments.of("", ""),
        Arguments.of("https://example.org", ""),
        Arguments.of("https://example.org/", ""),
        Arguments.of("https://example.org/molgenis", "/molgenis"),
        Arguments.of("https://example.org/a/b", "/a/b"),
        Arguments.of("https://example.org/a/b/", "/a/b"),
        Arguments.of("https://example.org:8443/Mol.genis_2-x", "/Mol.genis_2-x"),
        Arguments.of("/molgenis", ""));
  }

  @ParameterizedTest
  @MethodSource("servicePaths")
  void getReadsThePathOfTheServiceUrl(String serviceUrl, String expected) throws Exception {
    new EnvironmentVariables(MOLGENIS_SERVICE_URL, serviceUrl)
        .execute(() -> assertEquals(expected, BasePath.get()));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://example.org/a'b",
        "https://example.org/a%20b",
        "https://example.org/a%2Fb",
        "https://example.org/a//b",
        "https://example.org/a/../b",
        "https://example.org/..",
        "https://example.org/a;b",
        "https://example.org/a(b)",
        "https://example.org/a b",
        "https://example.org/caf\u00e9"
      })
  void getRefusesCharactersOutsideTheAllowedSet(String serviceUrl) throws Exception {
    new EnvironmentVariables(MOLGENIS_SERVICE_URL, serviceUrl)
        .execute(() -> assertThrows(MolgenisException.class, BasePath::get));
  }

  @Test
  void getSaysAnUnparsableValueIsNotAValidUrl() throws Exception {
    new EnvironmentVariables(MOLGENIS_SERVICE_URL, "http://example.com/foo bar")
        .execute(
            () -> {
              MolgenisException e = assertThrows(MolgenisException.class, BasePath::get);
              assertTrue(e.getMessage().contains("not a valid URL"), e.getMessage());
            });
  }

  static Stream<Arguments> links() {
    return Stream.of(
        Arguments.of("https://example.org/a/b", "{basePath}/apps/central/", "/a/b/apps/central/"),
        Arguments.of("https://example.org/a/b/", "{basePath}/apps/central/", "/a/b/apps/central/"),
        Arguments.of("", "{basePath}/apps/central/", "/apps/central/"),
        Arguments.of("https://example.org", "{basePath}/apps/central/", "/apps/central/"),
        Arguments.of("https://example.org/a/b", "/apps/central/", "/apps/central/"),
        Arguments.of("https://example.org/a/b", "tables", "tables"),
        Arguments.of("https://example.org/a/b", "https://other.org/x", "https://other.org/x"));
  }

  @ParameterizedTest
  @MethodSource("links")
  void fillInReplacesThePlaceholderWithThePathOrNothingAtTheRoot(
      String serviceUrl, String link, String expected) throws Exception {
    new EnvironmentVariables(MOLGENIS_SERVICE_URL, serviceUrl)
        .execute(() -> assertEquals(expected, BasePath.fillIn(link)));
  }
}
