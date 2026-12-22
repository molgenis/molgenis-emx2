package org.molgenis.emx2.web.lens;

import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;

import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.InternalServerErrorResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.CountGroup;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.SqlQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Counts patients and their samples for a Lens query */
public final class LensApi {
  private static final Logger logger = LoggerFactory.getLogger(LensApi.class);
  private static final String COUNT_FAILED = "The database could not count.";

  record Result(Map<String, Map<String, Integer>> stratifiers, Map<String, Integer> totals) {}

  private LensApi() {
    // hide constructor
  }

  public static void create(Javalin app) {
    app.post("/{schema}/api/lens", LensApi::post);
  }

  private static void post(Context ctx) {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw forbidden(ctx.pathParam(SCHEMA));
    }
    LensMapping mapping = LensMapping.read(schema);
    mapping.stratifiers().values().forEach(LensApi::checkSupported);
    LensQuery query = LensQuery.parse(ctx.body(), mapping);
    AggregateLevel level = lowestLevel(schema, mapping, query);
    try {
      ctx.json(count(schema, mapping, query, level));
    } catch (MolgenisException e) {
      logger.warn("Lens count failed", e);
      throw new InternalServerErrorResponse(
          isTimeOut(e) ? COUNT_FAILED + " The query took too long." : COUNT_FAILED);
    }
  }

  private static boolean isTimeOut(MolgenisException exception) {
    return String.valueOf(exception.getMessage()).contains("due to timeout");
  }

  private static void checkSupported(LensMapping.Key stratifier) {
    if (stratifier.definition().type() != null || stratifier.definition().groupSize() != null) {
      throw new BadRequestResponse(
          "Stratifier '" + stratifier.name() + "': type and groupSize are not supported yet");
    }
  }

  private static AggregateLevel lowestLevel(Schema schema, LensMapping mapping, LensQuery query) {
    Stream<TableMetadata> blockTables =
        mapping.blocks().values().stream()
            .map(block -> schema.getMetadata().getTableMetadata(block.table()));
    Stream<TableMetadata> pathTables =
        Stream.concat(query.keys(), mapping.stratifiers().values().stream())
            .flatMap(key -> key.tables().stream());
    AggregateLevel level =
        Stream.concat(blockTables, pathTables)
            .map(
                table ->
                    PermissionEvaluator.getAggregateLevel(
                        schema.getDatabase().getSchema(table.getSchemaName()), table))
            .min(Comparator.naturalOrder())
            .orElse(AggregateLevel.NONE);
    if (!level.isAtLeast(AggregateLevel.RANGE)) {
      throw forbidden(schema.getName());
    }
    return level;
  }

  private static ForbiddenResponse forbidden(String schemaName) {
    return new ForbiddenResponse("You need at least the Range role on schema " + schemaName);
  }

  private static Result count(
      Schema schema, LensMapping mapping, LensQuery query, AggregateLevel level) {
    Map<String, Integer> totals = new LinkedHashMap<>();
    mapping
        .blocks()
        .keySet()
        .forEach(
            block -> totals.put(block, rows(schema, mapping, query, block).countDistinct(level)));
    boolean hidden =
        !level.isAtLeast(AggregateLevel.COUNT)
            && fewPatients(schema, mapping, query, level, totals.get(mapping.patientBlock()));
    Map<String, Map<String, Integer>> stratifiers = new LinkedHashMap<>();
    mapping
        .stratifiers()
        .forEach(
            (name, key) ->
                stratifiers.put(
                    name,
                    hidden
                        ? Map.of()
                        : rows(schema, mapping, query, key.block())
                            .countDistinctPer(group(key), level)));
    return new Result(stratifiers, totals);
  }

  private static Query rows(Schema schema, LensMapping mapping, LensQuery query, String block) {
    Query rows = schema.getTable(mapping.blocks().get(block).table()).query();
    query.filter(block).ifPresent(rows::where);
    return rows;
  }

  private static CountGroup group(LensMapping.Key stratifier) {
    Map<String, String> codes = new HashMap<>();
    stratifier
        .values()
        .forEach((code, terms) -> terms.forEach(term -> codes.putIfAbsent(term, code)));
    return new CountGroup(stratifier.path(), codes, null);
  }

  /**
   * A total of 10 below Count can stand for fewer patients, but countDistinctPer gives no values
   * for fewer than 10 rows, so group the patients by their key and see whether anything comes back.
   */
  private static boolean fewPatients(
      Schema schema, LensMapping mapping, LensQuery query, AggregateLevel level, int total) {
    if (total != SqlQuery.AGGREGATE_COUNT_THRESHOLD) {
      return total == 0;
    }
    TableMetadata patients =
        schema.getMetadata().getTableMetadata(mapping.blocks().get(mapping.patientBlock()).table());
    Column key = patients.getPrimaryKeyColumns().getFirst();
    List<String> path = new ArrayList<>(List.of(key.getName()));
    while (key.isReference() && !key.isOntology() && key.getReferences().size() > 1) {
      key = key.getRefTable().getPrimaryKeyColumns().getFirst();
      path.add(key.getName());
    }
    return rows(schema, mapping, query, mapping.patientBlock())
        .countDistinctPer(new CountGroup(path, Map.of(), null), level)
        .isEmpty();
  }
}
