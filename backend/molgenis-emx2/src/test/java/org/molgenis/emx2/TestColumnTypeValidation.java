package org.molgenis.emx2;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.ColumnType.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TestColumnTypeValidation {

  @Test
  void testEmailValidation() {
    try {
      EMAIL.validate("test");
    } catch (MolgenisException e) {
      assertEquals("Validation failed: 'test' is not valid EMAIL", e.getMessage());
    }

    EMAIL.validate("c.stroomberg@rug.com");
    EMAIL.validate("teSt@hoMe.nL");
    EMAIL.validate("test+test@home.nl");
    EMAIL.validate("üse@bar.com");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "test.com/",
        "https://test.com/{invalid_brackets}",
        "https://test.com/no space allowed"
      })
  void validationShouldFail(String url) {
    MolgenisException exception =
        assertThrows(MolgenisException.class, () -> HYPERLINK.validate(url));
    assertEquals("Validation failed: '" + url + "' is not valid HYPERLINK", exception.getMessage());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://test.com/",
        "http://localhost:8080/",
        "https://test.com/-a-zA-Z0-9@:;%._+~#?!&//=<>()"
      })
  void validationShouldPass(String url) {
    assertDoesNotThrow(() -> HYPERLINK.validate(url));
  }

  @Test
  void testNonNegativeIntValidation() {
    try {
      NON_NEGATIVE_INT.validate(-1);
    } catch (MolgenisException e) {
      assertEquals("Validation failed: '-1' is not valid NON_NEGATIVE_INT", e.getMessage());
    }

    NON_NEGATIVE_INT.validate(0);
  }
}
