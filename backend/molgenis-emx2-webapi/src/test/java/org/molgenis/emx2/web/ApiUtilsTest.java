package org.molgenis.emx2.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.molgenis.emx2.web.Constants.INCLUDE_SYSTEM_COLUMNS;

import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.molgenis.emx2.UpdateMode;

class ApiUtilsTest {

  @Test
  void includeSystemColumnsTest() {
    Context ctx = mock(Context.class);
    when(ctx.queryParam(INCLUDE_SYSTEM_COLUMNS)).thenReturn("true");
    assertTrue(ApiUtils.includeSystemColumns(ctx));
  }

  @Nested
  class GetUpdateMode {

    @Test
    void givenNoMode_thenReturnDefaultMode() {
      assertEquals(UpdateMode.DEFAULT_MODE, ApiUtils.getUpdateMode(contextWithMode(null)));
    }

    @Test
    void givenMode_thenReturnMatchingMode() {
      assertEquals(UpdateMode.UPDATE, ApiUtils.getUpdateMode(contextWithMode("UPDATE")));
    }

    @Test
    void givenModeWithOtherCaseAndSpaces_thenReturnMatchingMode() {
      assertEquals(UpdateMode.OVERWRITE, ApiUtils.getUpdateMode(contextWithMode(" overWrite ")));
    }

    @Test
    void givenUnknownMode_thenThrowBadRequest() {
      Context ctx = contextWithMode("bogus");

      BadRequestResponse exception =
          assertThrows(BadRequestResponse.class, () -> ApiUtils.getUpdateMode(ctx));

      assertEquals("Invalid mode: bogus", exception.getMessage());
    }

    private static Context contextWithMode(String mode) {
      Context ctx = mock(Context.class);
      when(ctx.queryParam("mode")).thenReturn(mode);
      return ctx;
    }
  }
}
