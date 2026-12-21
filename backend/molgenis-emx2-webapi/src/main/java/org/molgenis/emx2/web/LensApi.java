package org.molgenis.emx2.web;

import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;

import io.javalin.Javalin;
import io.javalin.http.Context;
import java.time.LocalDate;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.lens.LensCounts;

/** The route of the Lens endpoint, which counts what the BBMRI Locator asks for. */
public final class LensApi {

  private LensApi() {
    // no instances
  }

  public static void create(Javalin app) {
    app.post("/{schema}/api/lens", LensApi::postTree);
  }

  private static void postTree(Context ctx) {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException("Schema " + ctx.pathParam(SCHEMA) + " unknown");
    }
    ctx.json(LensCounts.answer(schema, ctx.body(), LocalDate.now()));
  }
}
