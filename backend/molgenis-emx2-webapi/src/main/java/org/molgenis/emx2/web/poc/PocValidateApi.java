package org.molgenis.emx2.web.poc;

import static org.molgenis.emx2.web.MolgenisWebservice.getTableByIdOrName;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.utils.TypeUtils;

/**
 * PoC: {@code POST /{schema}/api/json/{table}/_validate} takes the same JSON rows as {@code
 * /api/json/{table}}, writes them in a transaction that is rolled back, and answers every error.
 */
public final class PocValidateApi {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private PocValidateApi() {}

  public static void create(Javalin app) {
    app.post("/{schema}/api/json/{table}/_validate", PocValidateApi::validate);
  }

  private static void validate(Context ctx) throws Exception {
    Table table = getTableByIdOrName(ctx);
    Object body = MAPPER.readValue(ctx.body(), Object.class);
    if (!(body instanceof List<?> list)) {
      throw new MolgenisException("Body must be a JSON array of rows");
    }
    @SuppressWarnings("unchecked")
    List<Row> rows = TypeUtils.convertToRows(table.getMetadata(), (List<Map<String, Object>>) list);
    RowValidator.Result result =
        RowValidator.validate(
            table.getSchema().getDatabase(),
            table.getSchema().getName(),
            table.getName(),
            rows,
            enumParam(ctx, "mode", RowValidator.Mode.SAVE),
            enumParam(ctx, "strategy", RowValidator.Strategy.SAVEPOINT));
    ctx.json(result);
  }

  private static <E extends Enum<E>> E enumParam(Context ctx, String name, E defaultValue) {
    String value = ctx.queryParam(name);
    return value == null
        ? defaultValue
        : Enum.valueOf(defaultValue.getDeclaringClass(), value.toUpperCase(Locale.ROOT));
  }
}
