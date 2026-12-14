package org.molgenis.emx2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.ColumnType.*;

import org.junit.jupiter.api.Test;

public class TestColumnTypeValidation {
  @Test
  public void testEmailValidation() {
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

  @Test
  public void testHyperlinkValidation() {
    try {
      HYPERLINK.validate("test");
    } catch (MolgenisException e) {
      assertEquals("Validation failed: 'test' is not valid HYPERLINK", e.getMessage());
    }
    try {
      HYPERLINK.validate("test.com/");
    } catch (MolgenisException e) {
      assertEquals("Validation failed: 'test.com/' is not valid HYPERLINK", e.getMessage());
    }
    try {
      HYPERLINK.validate("https://test.com/{invalid_brackets}");
    } catch (MolgenisException e) {
      assertEquals(
          "Validation failed: 'https://test.com/{invalid_brackets}' is not valid HYPERLINK",
          e.getMessage());
    }
    try {
      HYPERLINK.validate("https://test.com/no space allowed");
    } catch (MolgenisException e) {
      assertEquals(
          "Validation failed: 'https://test.com/no space allowed' is not valid HYPERLINK",
          e.getMessage());
    }

    HYPERLINK.validate("https://test.com/");
    HYPERLINK.validate("http://localhost:8080/");
    HYPERLINK.validate("https://test.com/-a-zA-Z0-9@:;%._+~#?!&//=()");
  }

  @Test
  public void testNonNegativeIntValidation() {
    try {
      NON_NEGATIVE_INT.validate(-1);
    } catch (MolgenisException e) {
      assertEquals("Validation failed: '-1' is not valid NON_NEGATIVE_INT", e.getMessage());
    }

    NON_NEGATIVE_INT.validate(0);
  }
}
