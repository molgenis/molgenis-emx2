package org.molgenis.emx2.web;

import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;

import io.javalin.Javalin;
import io.javalin.http.Context;
import java.io.EOFException;
import java.io.IOException;
import java.util.Map;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;

/**
 * POST /{schema}/api/vcf: one VCF file as body, plain, gzipped or bgzipped, loaded in one
 * transaction into `Observed variants`. Optional parameters: assembly=GRCh38, experiment=id.
 */
public final class VcfApi {

  private static final String ASSEMBLY = "assembly";
  private static final String EXPERIMENT = "experiment";

  private VcfApi() {
    // hide constructor
  }

  public static void create(Javalin app) {
    app.post("/{schema}/api/vcf", VcfApi::postVcf);
  }

  static void postVcf(Context ctx) throws IOException {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new MolgenisException(
          "Schema '"
              + ctx.pathParam(MolgenisWebservice.SCHEMA)
              + "' unknown. Might you need to sign in or ask permission?");
    }
    requireRights(schema);
    VcfImport.Result[] result = new VcfImport.Result[1];
    try (VcfInput input = VcfInput.open(ctx.bodyInputStream())) {
      schema.tx(
          db ->
              result[0] =
                  VcfImport.load(
                      db.getSchema(schema.getName()),
                      input,
                      parameter(ctx, ASSEMBLY),
                      parameter(ctx, EXPERIMENT)));
    } catch (EOFException e) {
      throw new MolgenisException(VcfInput.GZIP_ENDING_MISSING, e);
    }
    ctx.json(
        Map.of(
            "message",
            "Added %d, updated %d and skipped %d observed variants"
                .formatted(result[0].added(), result[0].updated(), result[0].skipped()),
            "added",
            result[0].added(),
            "updated",
            result[0].updated(),
            "skipped",
            result[0].skipped()));
  }

  private static String parameter(Context ctx, String name) {
    String value = ctx.queryParam(name);
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static void requireRights(Schema schema) {
    Table table = schema.getTable(VcfImport.OBSERVED);
    if (table == null) {
      throw new MolgenisException(
          "Schema "
              + schema.getName()
              + " has no table '"
              + VcfImport.OBSERVED
              + "'. Create the schema from the template PATIENT_REGISTRY_BETA, or upload the model"
              + " file patient_registry_beta.csv to it, before you load a VCF file");
    }
    boolean allowed =
        PermissionEvaluator.isAdmin(schema)
            || (PermissionEvaluator.canInsert(schema, table.getMetadata())
                && PermissionEvaluator.canUpdate(schema, table.getMetadata()));
    if (!allowed) {
      throw new MolgenisException(
          "Permission denied: you need insert and update rights on '"
              + VcfImport.OBSERVED
              + "' in schema "
              + schema.getName()
              + " to load a VCF file");
    }
  }
}
