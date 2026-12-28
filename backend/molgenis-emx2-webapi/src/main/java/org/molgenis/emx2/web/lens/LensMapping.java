package org.molgenis.emx2.web.lens;

import static java.util.Objects.requireNonNullElse;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.InternalServerErrorResponse;
import io.javalin.http.NotFoundResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.cube.CubeFieldType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The setting lens_config of a schema, checked against the metadata that the caller can see */
record LensMapping(
    Map<String, Block> blocks,
    String patientBlock,
    Map<String, Key> filters,
    Map<String, Key> stratifiers,
    Map<String, Refback> refbacks) {

  static final String SETTING = "lens_config";
  private static final String KEY_PREFIX = "key '";
  private static final Logger logger = LoggerFactory.getLogger(LensMapping.class);
  private static final Set<ColumnType> NAMES =
      Set.of(ColumnType.STRING, ColumnType.TEXT, ColumnType.REF);
  private static final Set<ColumnType> NUMBERS = Set.of(ColumnType.INT, ColumnType.LONG);
  private static final Set<ColumnType> ALLELES = Set.of(ColumnType.STRING, ColumnType.TEXT);
  private static final Set<CubeFieldType> GROUPED = Set.of(CubeFieldType.VALUE, CubeFieldType.BIN);
  private static final Map<String, Set<ColumnType>> POSITION_COLUMNS =
      Map.of(
          LensPosition.BUILD_PART, NAMES,
          LensPosition.CHROMOSOME_PART, NAMES,
          LensPosition.START_PART, NUMBERS,
          LensPosition.STOP_PART, NUMBERS,
          LensPosition.REF_PART, ALLELES,
          LensPosition.ALT_PART, ALLELES);
  private static final ObjectMapper YAML =
      new ObjectMapper(new YAMLFactory())
          .enable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
          .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
          .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);

  record Block(
      String table,
      @Nullable String patient,
      Map<String, Definition> filters,
      Map<String, Definition> stratifiers) {
    Block {
      filters = requireNonNullElse(filters, Map.of());
      stratifiers = requireNonNullElse(stratifiers, Map.of());
    }
  }

  /**
   * The refback from the patient table to the table of a block. If it leads to a parent of that
   * table, the table classes are those of the rows that belong to the block.
   */
  record Refback(String column, List<String> tableClasses) {

    boolean isInherited(Key key) {
      TableMetadata declaring = key.tables().get(1);
      return !tableClasses.contains(tableClass(declaring));
    }
  }

  /** What a filter of a key can ask for */
  enum Kind {
    VALUE,
    DATE,
    PERIOD,
    AGE,
    POSITION
  }

  record Definition(
      String path,
      @Nullable String type,
      @Nullable Map<String, String> columns,
      @Nullable Map<String, List<String>> values,
      @Nullable Integer groupSize) {}

  /** A filter or stratifier, with the tables that it reads and the last column of its path */
  record Key(
      String name,
      String block,
      Definition definition,
      List<String> path,
      List<TableMetadata> tables,
      Column end,
      Map<String, List<String>> values,
      Kind kind) {

    /** The size of an age group, or null when the key does not count in years */
    @Nullable
    Integer yearsPerGroup() {
      if (kind != Kind.AGE && kind != Kind.PERIOD) {
        return null;
      }
      return requireNonNullElse(definition.groupSize(), 1);
    }

    /** Whether the path ends at a column of an ontology, such as the code of a term */
    boolean isTermAttribute() {
      return path.size() > 1
          && !end.isReference()
          && end.getTable().getTableType() == TableType.ONTOLOGIES;
    }

    /** Whether a cube groups the values in ranges */
    boolean isBinned() {
      return fieldType() == CubeFieldType.BIN;
    }

    private CubeFieldType fieldType() {
      return CubeFieldType.of(end.getTable(), path.size() == 1, end);
    }

    private boolean canBeStratifier() {
      if (isTermAttribute()) {
        return !end.isArray();
      }
      return yearsPerGroup() != null || end.isReference() || GROUPED.contains(fieldType());
    }
  }

  static LensMapping read(Schema schema) {
    Map<String, Block> blocks = parse(schema);
    List<String> patientBlocks =
        blocks.keySet().stream().filter(name -> blocks.get(name).patient() == null).toList();
    if (patientBlocks.size() != 1) {
      throw wrong("exactly one block must have no 'patient' column, found " + patientBlocks);
    }
    String patientBlock = patientBlocks.getFirst();
    TableMetadata patients = blockTable(schema, patientBlock, blocks.get(patientBlock));
    Map<String, Key> filters = new LinkedHashMap<>();
    Map<String, Key> stratifiers = new LinkedHashMap<>();
    blocks.forEach(
        (name, block) -> {
          TableMetadata table = blockTable(schema, name, block);
          if (block.patient() != null) {
            checkPatientColumn(name, table, block.patient(), patients);
          }
          block
              .filters()
              .forEach(
                  (key, definition) -> {
                    Key filter =
                        resolve(key, name, table, definition, valuesOf(block, key, definition));
                    if (filter.path().size() > 1
                        && filter.values().values().stream().anyMatch(LensMapping::hasNull)) {
                      throw wrong(
                          KEY_PREFIX + key + "': a filter takes null only on a path of one column");
                    }
                    add(filters, filter);
                  });
          block
              .stratifiers()
              .forEach(
                  (key, definition) -> {
                    Key stratifier =
                        resolve(key, name, table, definition, valuesOf(block, key, definition));
                    if (stratifier.kind() == Kind.POSITION) {
                      throw wrong(KEY_PREFIX + key + "': a position cannot be a stratifier");
                    }
                    if (!stratifier.canBeStratifier()) {
                      throw wrong(
                          KEY_PREFIX
                              + key
                              + "', path '"
                              + definition.path()
                              + "': cannot count per value of this column");
                    }
                    add(stratifiers, stratifier);
                  });
        });
    Map<String, Refback> refbacks = new LinkedHashMap<>();
    blocks.forEach(
        (name, block) -> {
          if (block.patient() != null && !block.filters().isEmpty()) {
            refbacks.put(name, refback(patients, blockTable(schema, name, block), block.patient()));
          }
        });
    return new LensMapping(blocks, patientBlock, filters, stratifiers, refbacks);
  }

  private static boolean hasNull(List<String> terms) {
    return terms.stream().anyMatch(Objects::isNull);
  }

  private static Refback refback(TableMetadata patients, TableMetadata rows, String patientColumn) {
    for (TableMetadata target = rows; target != null; target = target.getInheritedTable()) {
      for (Column column : patients.getColumns()) {
        if (column.isRefback()
            && patientColumn.equals(column.getRefBack())
            && isSameTable(refTable(column), target)) {
          return new Refback(column.getName(), target == rows ? List.of() : tableClasses(rows));
        }
      }
    }
    throw wrong(
        "table '"
            + patients.getTableName()
            + "' needs a refback to column '"
            + patientColumn
            + "' of table '"
            + rows.getTableName()
            + "'");
  }

  private static List<String> tableClasses(TableMetadata table) {
    return Stream.concat(Stream.of(table), table.getSubclassTables().stream())
        .map(LensMapping::tableClass)
        .toList();
  }

  private static String tableClass(TableMetadata table) {
    return table.getSchemaName() + "." + table.getTableName();
  }

  private static Map<String, Block> parse(Schema schema) {
    String yaml = schema.getMetadata().getSetting(SETTING);
    if (yaml == null || yaml.isBlank()) {
      throw new NotFoundResponse("Schema " + schema.getName() + " has no setting " + SETTING);
    }
    try {
      Map<String, Block> blocks = YAML.readValue(yaml, new TypeReference<Map<String, Block>>() {});
      if (blocks == null || blocks.containsValue(null)) {
        throw wrong("cannot be read: a block is empty");
      }
      return blocks;
    } catch (JsonProcessingException e) {
      throw wrong("cannot be read" + reason(e));
    }
  }

  /** Jackson names Java classes in the message of a value of the wrong shape, so name its place */
  private static String reason(JsonProcessingException exception) {
    if (exception.getCause() instanceof JsonProcessingException cause) {
      return ": " + cause.getOriginalMessage();
    }
    if (exception instanceof JsonMappingException mapping) {
      return " at '"
          + mapping.getPath().stream()
              .map(JsonMappingException.Reference::getFieldName)
              .filter(Objects::nonNull)
              .collect(Collectors.joining("."))
          + "'";
    }
    return ": " + exception.getOriginalMessage();
  }

  private static TableMetadata blockTable(Schema schema, String name, Block block) {
    TableMetadata table =
        block.table() == null ? null : schema.getMetadata().getTableMetadata(block.table());
    if (table == null) {
      throw wrong("block '" + name + "' names unknown table '" + block.table() + "'");
    }
    return table;
  }

  private static void checkPatientColumn(
      String block, TableMetadata table, String columnName, TableMetadata patients) {
    Column column = table.getColumnByNameIncludingSubclasses(columnName);
    if (column == null
        || !(column.isRef() || column.isRefArray())
        || !isSameOrSubtable(refTable(column), patients)) {
      throw wrong(
          "block '"
              + block
              + "': column '"
              + columnName
              + "' does not point to table '"
              + patients.getTableName()
              + "'");
    }
  }

  private static boolean isSameOrSubtable(TableMetadata table, TableMetadata parent) {
    for (TableMetadata step = table; step != null; step = step.getInheritedTable()) {
      if (isSameTable(step, parent)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isSameTable(TableMetadata one, TableMetadata other) {
    return one.getSchemaName().equals(other.getSchemaName())
        && one.getTableName().equals(other.getTableName());
  }

  @Nullable
  private static Map<String, List<String>> valuesOf(
      Block block, String key, @Nullable Definition definition) {
    if (definition != null && definition.values() != null) {
      return definition.values();
    }
    Definition filter = block.filters().get(key);
    return filter == null ? null : filter.values();
  }

  private static void add(Map<String, Key> keys, Key key) {
    if (keys.put(key.name(), key) != null) {
      throw wrong(KEY_PREFIX + key.name() + "' is used twice");
    }
  }

  private static Key resolve(
      String name,
      String block,
      TableMetadata table,
      Definition definition,
      @Nullable Map<String, List<String>> values) {
    if (definition == null || definition.path() == null) {
      throw wrong(KEY_PREFIX + name + "' has no path");
    }
    Map<String, List<String>> terms = requireNonNullElse(values, Map.of());
    terms.forEach(
        (code, listed) -> {
          if (listed == null || listed.isEmpty()) {
            throw wrong(KEY_PREFIX + name + "': code '" + code + "' lists no term");
          }
        });
    String where = KEY_PREFIX + name + "', path '" + definition.path() + "': ";
    List<String> path = List.of(definition.path().split("\\.", -1));
    List<TableMetadata> tables = new ArrayList<>(List.of(table));
    TableMetadata current = table;
    Column column = null;
    for (String step : path) {
      if (column != null) {
        if (!column.isReference()) {
          throw wrong(where + "cannot continue after column '" + column.getName() + "'");
        }
        current = refTable(column);
        tables.add(current);
      }
      column = column(current, step, where);
      tables.add(column.getTable());
    }
    Kind kind = kind(definition, column, where);
    if (kind == Kind.POSITION) {
      checkPositionColumns(definition, column, tables, where);
    } else if (definition.columns() != null) {
      throw wrong(where + "only the type position has 'columns'");
    } else if (!hasSingleValue(column)) {
      throw wrong(where + "does not end in a column with a single value");
    }
    checkGroupSize(definition, kind, where);
    return new Key(name, block, definition, path, tables, column, terms, kind);
  }

  private static Column column(TableMetadata table, String name, String where) {
    Column column = table.getColumnByNameIncludingSubclasses(name);
    if (column == null) {
      throw wrong(where + "unknown column '" + name + "'");
    }
    if (table.getColumn(name) == null && isDeclaredBySeveralTables(table, name)) {
      throw wrong(where + "more than one table has a column '" + name + "'");
    }
    return column;
  }

  private static Kind kind(Definition definition, Column column, String where) {
    ColumnType type = column.getColumnType().getBaseType();
    boolean isDate = type == ColumnType.DATE || type == ColumnType.DATE_ARRAY;
    if (definition.type() == null) {
      if (isDate) {
        return Kind.DATE;
      }
      boolean isPeriod = type == ColumnType.PERIOD || type == ColumnType.PERIOD_ARRAY;
      return isPeriod ? Kind.PERIOD : Kind.VALUE;
    }
    return switch (definition.type()) {
      case "age" -> {
        if (!isDate) {
          throw wrong(where + "the type age needs a date column");
        }
        yield Kind.AGE;
      }
      case "position" -> Kind.POSITION;
      default -> throw wrong(where + "unknown type '" + definition.type() + "'");
    };
  }

  private static void checkGroupSize(Definition definition, Kind kind, String where) {
    Integer groupSize = definition.groupSize();
    if (groupSize == null) {
      return;
    }
    if (kind != Kind.AGE && kind != Kind.PERIOD) {
      throw wrong(where + "groupSize needs a period column or the type age");
    }
    if (groupSize < 1) {
      throw wrong(where + "groupSize must be 1 or more");
    }
  }

  private static void checkPositionColumns(
      Definition definition, Column end, List<TableMetadata> tables, String where) {
    Map<String, String> columns = requireNonNullElse(definition.columns(), Map.of());
    if (!columns.keySet().equals(POSITION_COLUMNS.keySet())) {
      throw wrong(where + "the type position needs 'columns' " + POSITION_COLUMNS.keySet());
    }
    if (!end.isReference() || end.isOntology()) {
      throw wrong(where + "the type position needs a path that ends at a table of variants");
    }
    TableMetadata variants = refTable(end);
    tables.add(variants);
    POSITION_COLUMNS.forEach(
        (part, types) -> {
          Column column = column(variants, columns.get(part), where);
          if (column.isReference()) {
            refTable(column);
          }
          if (!types.contains(column.getColumnType().getBaseType())) {
            throw wrong(
                where + "column '" + column.getName() + "' of '" + part + "' is not " + types);
          }
          tables.add(column.getTable());
        });
  }

  private static boolean isDeclaredBySeveralTables(TableMetadata table, String columnName) {
    return table.getColumnsIncludingSubclasses().stream()
            .filter(column -> column.getName().equals(columnName))
            .map(Column::getTableName)
            .distinct()
            .count()
        > 1;
  }

  private static boolean hasSingleValue(Column column) {
    if (column.isRefback() || column.isFile() || column.isHeading()) {
      return false;
    }
    if (!column.isReference()) {
      return true;
    }
    refTable(column);
    return column.isOntology() || column.getReferences().size() == 1;
  }

  private static TableMetadata refTable(Column column) {
    try {
      return column.getRefTable();
    } catch (MolgenisException e) {
      logger.debug("No access to the table that column {} points to", column.getName(), e);
      throw new ForbiddenResponse(
          "You need a role on schema " + column.getRefSchemaName() + " to query this schema");
    }
  }

  private static InternalServerErrorResponse wrong(String reason) {
    return new InternalServerErrorResponse(SETTING + ": " + reason);
  }
}
