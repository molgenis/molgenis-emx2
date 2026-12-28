package org.molgenis.emx2.web.lens;

import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.InternalServerErrorResponse;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.molgenis.emx2.AggregateLevel;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionDeniedException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Counts patients and their samples for a Lens query */
public final class LensApi {
  private static final Logger logger = LoggerFactory.getLogger(LensApi.class);
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String COUNT = "_count";

  /** A rounded count of 10 can stand for 1 to 10 rows */
  private static final int FEW_ROWS = 10;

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
    LensQuery query = LensQuery.parse(ctx.body(), mapping);
    AggregateLevel level = lowestLevel(schema, mapping, query);
    try {
      ctx.json(count(schema, mapping, query, level));
    } catch (PermissionDeniedException e) {
      throw new ForbiddenResponse(e.getMessage());
    } catch (MolgenisException e) {
      logger.warn("Lens count failed", e);
      throw new InternalServerErrorResponse(
          isTimeOut(e) ? COUNT_FAILED + " The query took too long." : COUNT_FAILED);
    }
  }

  private static boolean isTimeOut(MolgenisException exception) {
    String message = String.valueOf(exception.getMessage());
    return Stream.of("due to timeout", "did not finish within", "Try again later")
        .anyMatch(message::contains);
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
    for (String block : mapping.blocks().keySet()) {
      List<Map<String, Object>> rows = cube(schema, mapping, query, block, s(COUNT));
      totals.put(block, rows.isEmpty() ? 0 : count(rows.getFirst()));
    }
    Map<String, Map<String, Integer>> stratifiers = new LinkedHashMap<>();
    mapping
        .stratifiers()
        .forEach(
            (name, key) -> {
              boolean isHidden =
                  !level.isAtLeast(AggregateLevel.COUNT)
                      && Math.min(totals.get(mapping.patientBlock()), totals.get(key.block()))
                          <= FEW_ROWS;
              stratifiers.put(name, isHidden ? Map.of() : chart(schema, mapping, query, key));
            });
    return new Result(stratifiers, totals);
  }

  private static List<Map<String, Object>> cube(
      Schema schema, LensMapping mapping, LensQuery query, String block, SelectColumn... select) {
    Query cube = schema.cube(mapping.blocks().get(block).table()).select(select);
    query.filter(block).ifPresent(cube::where);
    try {
      return JSON.readValue(
              cube.retrieveJSON(), new TypeReference<Map<String, List<Map<String, Object>>>>() {})
          .values()
          .iterator()
          .next();
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot read the cube", e);
    }
  }

  private static Map<String, Integer> chart(
      Schema schema, LensMapping mapping, LensQuery query, LensMapping.Key key) {
    LensChart chart = LensChart.of(schema, key);
    Map<String, Integer> result = new LinkedHashMap<>();
    for (Map<String, Object> group :
        cube(schema, mapping, query, key.block(), s(COUNT), chart.dimension())) {
      if (group.get(LensChart.VALUE) instanceof Map<?, ?> value) {
        chart
            .lensName(String.valueOf(value.get("name")))
            .ifPresent(name -> result.put(name, count(group)));
      }
    }
    return result;
  }

  private static int count(Map<String, Object> group) {
    return ((Number) group.get(COUNT)).intValue();
  }
}
