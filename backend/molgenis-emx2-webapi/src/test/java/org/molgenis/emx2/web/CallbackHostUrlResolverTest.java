package org.molgenis.emx2.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CallbackHostUrlResolverTest {

  private final CallbackHostUrlResolver resolver =
      new CallbackHostUrlResolver("https://emx2.example.org, https://catalogue.example.org/");

  @Test
  void callbackStaysOnTheHostWhereTheSignInStarted() {
    assertEquals("https://catalogue.example.org", resolver.baseUrlFor("catalogue.example.org"));
    assertEquals("https://emx2.example.org", resolver.baseUrlFor("EMX2.example.org"));
  }

  @Test
  void unknownHostGetsTheFirstBaseUrl() {
    assertEquals("https://emx2.example.org", resolver.baseUrlFor("evil.example.com"));
    assertEquals("https://emx2.example.org/_callback", resolver.compute("_callback", null));
  }

  @Test
  void singleBaseUrlKeepsTheOldBehaviour() {
    CallbackHostUrlResolver single = new CallbackHostUrlResolver("http://localhost:8080");
    assertEquals("http://localhost:8080/_callback", single.compute("/_callback", null));
  }

  @Test
  void absoluteUrlsAreLeftAlone() {
    assertEquals(
        "https://idp.example.org/logout", resolver.compute("https://idp.example.org/logout", null));
  }

  @Test
  void invalidBaseUrlsAreIgnored() {
    CallbackHostUrlResolver resolver = new CallbackHostUrlResolver("emx2.example.org,");
    assertEquals("", resolver.baseUrlFor("emx2.example.org"));
  }
}
