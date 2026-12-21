package org.molgenis.emx2.web;

import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;

import io.javalin.Javalin;
import io.javalin.http.Context;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.tasks.Task;

/**
 * POST /{schema}/api/vcf: one VCF file as body, plain, gzipped or bgzipped, loaded in one
 * transaction into `Variant observations`, and into `Genomic variants` for new variants. Optional
 * parameters: assembly=GRCh38, experiment=id.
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
    String async = ctx.queryParam("async");
    if (async != null && !"false".equalsIgnoreCase(async)) {
      submitTask(ctx, schema);
      return;
    }
    VcfImport.Result result;
    try (VcfInput input = VcfInput.open(ctx.bodyInputStream())) {
      result =
          VcfImportTask.load(
              schema, input, parameter(ctx, ASSEMBLY), parameter(ctx, EXPERIMENT), count -> {});
    } catch (EOFException e) {
      throw new MolgenisException(VcfInput.GZIP_ENDING_MISSING, e);
    }
    ctx.json(
        Map.of(
            "message",
            result.message(),
            "added",
            result.added(),
            "updated",
            result.updated(),
            "skipped",
            result.skipped()));
  }

  /** The body goes to a temporary file, because the request ends before the task reads it. */
  private static void submitTask(Context ctx, Schema schema) throws IOException {
    Path file = Files.createTempFile("vcf-upload", ".tmp");
    try (InputStream body = ctx.bodyInputStream()) {
      Files.copy(body, file, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException | RuntimeException e) {
      Files.deleteIfExists(file);
      throw e;
    }
    Task task =
        new VcfImportTask(schema, file, parameter(ctx, ASSEMBLY), parameter(ctx, EXPERIMENT));
    String id = TaskApi.submit(task, ctx.queryParam("parentJob"));
    ctx.json(new TaskReference(id, schema));
  }

  private static String parameter(Context ctx, String name) {
    String value = ctx.queryParam(name);
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static void requireRights(Schema schema) {
    Table observed = requireTable(schema, VcfImport.OBSERVED);
    Table variants = requireTable(schema, VcfImport.VARIANTS);
    boolean allowed =
        PermissionEvaluator.isAdmin(schema)
            || (PermissionEvaluator.canInsert(schema, observed.getMetadata())
                && PermissionEvaluator.canUpdate(schema, observed.getMetadata())
                && PermissionEvaluator.canInsert(schema, variants.getMetadata()));
    if (!allowed) {
      throw new MolgenisException(
          "Permission denied: you need insert and update rights on '"
              + VcfImport.OBSERVED
              + "' and insert rights on '"
              + VcfImport.VARIANTS
              + "' in schema "
              + schema.getName()
              + " to load a VCF file");
    }
  }

  private static Table requireTable(Schema schema, String name) {
    Table table = schema.getTable(name);
    if (table == null) {
      throw new MolgenisException(
          "Schema "
              + schema.getName()
              + " has no table '"
              + name
              + "'. Create the schema from the template PATIENT_REGISTRY_BETA, or upload the model"
              + " file patient_registry_beta.csv to it, before you load a VCF file");
    }
    return table;
  }
}
