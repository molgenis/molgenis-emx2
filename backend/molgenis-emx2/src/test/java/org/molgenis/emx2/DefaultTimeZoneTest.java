package org.molgenis.emx2;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.ZoneId;
import java.util.TimeZone;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DefaultTimeZone(DefaultTimeZoneTest.OUTER_ZONE)
class DefaultTimeZoneTest {
  static final String OUTER_ZONE = "Pacific/Chatham";
  static final String NESTED_ZONE = "Asia/Kathmandu";
  static final String INHERITED_ZONE = "America/St_Johns";

  private static void assertDefaultTimeZone(String expected) {
    assertEquals(ZoneId.of(expected), ZoneId.systemDefault());
  }

  @Test
  void annotatedClass() {
    assertDefaultTimeZone(OUTER_ZONE);
  }

  @Nested
  class NestedWithoutAnnotation {
    @Test
    void usesEnclosingClassTimeZone() {
      assertDefaultTimeZone(OUTER_ZONE);
    }
  }

  @Nested
  @DefaultTimeZone(NESTED_ZONE)
  class NestedWithOwnAnnotation {
    @Test
    void usesOwnTimeZone() {
      assertDefaultTimeZone(NESTED_ZONE);
    }
  }

  @DefaultTimeZone(INHERITED_ZONE)
  abstract static class AnnotatedSuperclass {}

  @Nested
  class NestedInheritingAnnotation extends AnnotatedSuperclass {
    @Test
    void usesSuperclassTimeZone() {
      assertDefaultTimeZone(INHERITED_ZONE);
    }
  }
}
