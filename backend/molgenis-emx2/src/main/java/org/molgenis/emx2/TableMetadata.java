package org.molgenis.emx2;

import static java.util.Arrays.stream;
import static org.jooq.impl.DSL.name;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Constants.FILE_CONTENTS;
import static org.molgenis.emx2.Constants.FILE_EXTENSION;
import static org.molgenis.emx2.Constants.FILE_FILENAME;
import static org.molgenis.emx2.Constants.FILE_MIMETYPE;
import static org.molgenis.emx2.Constants.FILE_SIZE;
import static org.molgenis.emx2.utils.TypeUtils.convertToPascalCase;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.impl.DSL;

public class TableMetadata extends HasLabelsDescriptionsAndSettings<TableMetadata>
    implements Comparable, HasSemantics {

  public static final String TABLE_NAME_MESSAGE =
      ": Table name must start with a letter, followed by zero or more letters, numbers, spaces or underscores. A space immediately before or after an underscore is not allowed. The character limit is 31.";
  public static final String SCHEMA_NAME_MESSAGE =
      ": Schema name must start with a letter, followed by zero or more letters, numbers, spaces, dashes or underscores. A space immediately before or after an underscore is not allowed. The character limit is 31.";
  private static final String NOT_FOUND_WITH_REF_SCHEMA_HINT =
      "not found or permission denied. If the table lives in another schema, provide refSchema.";
  // if a table extends another table (optional)
  public String inheritName = null;
  // to allow indicate that a table should be dropped
  protected boolean drop = false;
  // for refenence to another schema (rare use)
  protected String importSchema = null;
  // columns of the table (required)
  protected Map<String, Column> columns = new LinkedHashMap<>();
  // link to the schema this table is part of (optional)
  private SchemaMetadata schema;
  // name unique within this schema (required)
  protected String tableName;
  // old name, useful for alter table
  private String oldName;
  // use to classify the table, influences display, import, export, etc
  private TableType tableType = TableType.DATA;
  // table semantics, typically an ontology URI
  private Semantic[] semantics = null;
  // profiles to which this table belongs
  private String[] profiles;
  // per index its columns in order, separated by ','
  private String[] indexes = null;

  @Nullable
  @Override
  public Semantic[] getSemantics() {
    return semantics;
  }

  public TableMetadata setSemantics(Semantic[] semantics) {
    this.semantics = semantics;
    return this;
  }

  public TableMetadata setSemantics(String... semantics) {
    return setSemantics(
        semantics == null ? null : stream(semantics).map(Semantic::new).toArray(Semantic[]::new));
  }

  @Override
  public SemanticPrefixes getSemanticPrefixes() {
    return getSchema().getSemanticPrefixes();
  }

  public String[] getProfiles() {
    return profiles;
  }

  public TableMetadata setProfiles(String... profiles) {
    this.profiles = profiles;
    return this;
  }

  public TableMetadata(String tableName) {
    this.tableName = validateName(tableName);
  }

  private String validateName(String tableName) {
    // max length 31 because of Excel
    // we allow only graphql compatible names PLUS spaces
    if (!tableName.matches(Constants.TABLE_NAME_REGEX)) {
      throw new MolgenisException("Invalid table name '" + tableName + TABLE_NAME_MESSAGE);
    }
    return tableName.trim();
  }

  public TableMetadata(SchemaMetadata schema, String tableName) {
    this(tableName);
    this.schema = schema;
  }

  public TableMetadata(SchemaMetadata schema, TableMetadata metadata) {
    this.clearCache();
    this.schema = schema;
    this.sync(metadata);
  }

  public static TableMetadata table(String tableName) {
    return new TableMetadata(tableName);
  }

  public static TableMetadata table(String tableName, Column... columns) {
    TableMetadata tm = new TableMetadata(tableName);
    for (Column c : columns) {
      tm.add(c);
    }
    return tm;
  }

  public void sync(TableMetadata metadata) {
    // skip if same object!
    if (this != metadata) {
      clearCache();
      this.tableName = metadata.getTableName();
      this.labels = metadata.getLabels();
      this.descriptions = metadata.getDescriptions();
      this.oldName = metadata.getOldName();
      this.setSettingsWithoutReload(metadata.getSettings());
      for (Column c : metadata.columns.values()) {
        this.columns.put(c.getName(), new Column(this, c));
      }
      this.inheritName = metadata.getInheritName();
      this.importSchema = metadata.getImportSchema();
      this.semantics = metadata.getSemantics();
      this.profiles = metadata.getProfiles();
      this.tableType = metadata.getTableType();
      this.indexes = metadata.getIndexes();
    }
  }

  public String getTableName() {
    return tableName;
  }

  public String getIdentifier() {
    return convertToPascalCase(getTableName());
  }

  public SchemaMetadata getSchema() {
    return schema;
  }

  public void setSchema(SchemaMetadata schemaMetadata) {
    this.schema = schemaMetadata;
  }

  public List<Column> getColumns() {
    // we want to sort on position,
    // first external schema (because their positions local to that schema)
    // last we attach the 'meta
    Map<String, Column> external = new LinkedHashMap<>(); // external schema has own ordering
    Map<String, Column> internal = new LinkedHashMap<>();
    Map<String, Column> meta = new LinkedHashMap<>();

    if (getInheritedTable() != null) {
      // we create copies so we don't need worry on changes
      for (Column col : getInheritedTable().getColumns()) {
        if (col.isSystemColumn()) {
          meta.put(col.getName(), col);
          // sorting of external schema is seperate from internal schema
        } else if (!Objects.equals(col.getTable().getSchemaName(), getSchemaName())) {
          external.put(col.getName(), col);
        } else {
          internal.put(col.getName(), col);
        }
      }
    }

    // ignore primary key from child class because that is same as in inheritedTable
    for (Column col : getLocalColumns()) {
      if (!internal.containsKey(col.getName()) && !external.containsKey(col.getName())) {
        if (col.isSystemColumn()) {
          meta.put(col.getName(), new Column(col.getTable(), col));
          // sorting of external schema is seperate from internal schema
        } else {
          internal.put(col.getName(), new Column(col.getTable(), col));
        }
      }
    }

    // sort by position
    List<Column> externalList = new ArrayList<>(external.values());
    List<Column> internalList = new ArrayList<>(internal.values());
    List<Column> metaList = new ArrayList<>(meta.values());

    Collections.sort(externalList);
    Collections.sort(internalList);
    Collections.sort(metaList);

    List<Column> finalResult = new ArrayList<>();
    finalResult.addAll(externalList);
    finalResult.addAll(internalList);
    finalResult.addAll(metaList);
    return finalResult;
  }

  public List<Column> getColumnsWithoutHeadings() {
    return this.getColumns().stream().filter(c -> !c.isHeading()).toList();
  }

  public List<String> getPrimaryKeys() {
    List<String> primaryKey = new ArrayList<>();
    for (Column c : getColumns()) {
      if (c.getKey() == 1) {
        primaryKey.add(c.getName());
      }
    }
    return primaryKey;
  }

  public List<Column> getDownloadColumnNames() {
    List<Column> list = new ArrayList<>();
    for (Column column : getColumns()) {
      if (!column.isHeading()) {
        if (column.isFile()) {
          list.add(column(column.getName()));
          list.add(column(column.getName() + FILE_FILENAME));
        } else {
          list.add(column);
        }
      }
    }
    return getExpandedColumns(list);
  }

  public List<Column> getMutationColumns() {
    return getExpandedColumns(getStoredColumns());
  }

  /** returns columns including the nested composite key columns, needed to create the table */
  public List<Column> getExpandedColumns(List<Column> columns) {
    Map<String, Column> result =
        new LinkedHashMap<>(); // overlapping references can lead to duplicates
    for (Column c : columns) {
      if (c.isFile()) {
        result.put(c.getName(), new Column(c.getTable(), c.getName()));
        result.put(
            c.getName() + FILE_CONTENTS,
            new Column(c.getTable(), c.getName() + FILE_CONTENTS).setType(FILE));
        result.put(
            c.getName() + FILE_MIMETYPE, new Column(c.getTable(), c.getName() + FILE_MIMETYPE));
        result.put(
            c.getName() + FILE_FILENAME, new Column(c.getTable(), c.getName() + FILE_FILENAME));
        result.put(
            c.getName() + FILE_EXTENSION, new Column(c.getTable(), c.getName() + FILE_EXTENSION));
        result.put(
            c.getName() + FILE_SIZE,
            new Column(c.getTable(), c.getName() + FILE_SIZE).setType(INT));
      } else
      // expand composite keys if necessary
      if (c.isReference()) {
        for (Reference ref : c.getReferences()) {
          if (!ref.isOverlapping()) { // only add overlapping once
            // use old name to find original column
            result.put(ref.getColumnName(), ref.toPrimitiveColumn().setOldName(c.getName()));
          }
        }
      } else {
        result.put(c.getName(), c);
      }
    }
    return new ArrayList<>(result.values());
  }

  public List<Column> getNonInheritedColumns() {
    if (getInheritName() != null) {
      return this.columns.values().stream()
          .filter(c -> !requireInheritedTable().getColumnNames().contains(c.getName()))
          .collect(Collectors.toList());
    } else {
      return new ArrayList<>(this.columns.values());
    }
  }

  public List<Column> getStoredColumns() {
    return getLocalColumns().stream()
        .filter(c -> !c.isHeading() && !c.isRefback())
        .collect(Collectors.toList());
  }

  public List<Column> getLocalColumns() {
    Map<String, Column> result = new LinkedHashMap<>();
    // get primary key from parent, always first
    if (getInheritedTable() != null) {
      for (Column pkey : getInheritedTable().getPrimaryKeyColumns()) {
        // rewrite metadata to point to current table instead of parent table
        result.put(pkey.getName(), new Column(pkey).setTable(this));
      }
    }

    // get all implemented columns (keep superclass because of type)
    List<Column> columnList =
        new ArrayList<>(columns.values().stream().filter(c -> !c.isSystemColumn()).toList());
    Collections.sort(columnList);

    // add meta behind non-meta
    List<Column> metaList =
        new ArrayList<>(columns.values().stream().filter(Column::isSystemColumn).toList());
    columnList.addAll(metaList);

    for (Column c : columnList) {
      if (!result.containsKey(c.getName())) {
        result.put(c.getName(), c);
      }
    }

    return new ArrayList<>(result.values());
  }

  public List<String> getColumnNames() {
    return getColumns().stream().map(Column::getName).collect(Collectors.toList());
  }

  public List<String> getNonInheritedColumnNames() {
    // skip inherited
    if (getInheritName() != null) {
      TableMetadata inheritedTable = getInheritedTable();
      return getColumnNames().stream()
          .filter(c -> inheritedTable.getColumn(c) == null)
          .collect(Collectors.toList());
    }
    return getColumnNames();
  }

  public List<String> getNonReferencingColumnNames() {
    List<String> result = new ArrayList<>();
    for (Column c : getLocalColumns()) {
      if (!c.isReference()) {
        result.add(c.getName());
      }
    }
    return result;
  }

  public Column getColumn(String name) {
    if (columns.containsKey(name)) {
      return new Column(this, columns.get(name));
    }
    if (getInheritedTable() != null) {
      Column c = getInheritedTable().getColumn(name);
      if (c != null) {
        return new Column(c.getTable(), c);
      }
    }
    return null;
  }

  public Column getColumnByIdentifier(String identifier) {
    Column column =
        columns.values().stream()
            .filter(c -> c.getIdentifier().equals(identifier))
            .findFirst()
            .orElse(null);
    if (column == null && getInheritedTable() != null) {
      column = getInheritedTable().getColumnByIdentifier(identifier);
    }
    return column;
  }

  public TableMetadata add(Column... column) {
    for (Column c : column) {
      if (getInheritedTable() != null
          && getInheritedTable().getColumn(c.getName()) != null
          && !c.isPrimaryKey()) {
        throw new MolgenisException(
            "Cannot add column '"
                + getTableName()
                + "."
                + c.getName()
                + "': exists in extended table '"
                + getInheritName()
                + "'");
      }

      if (c.getPosition() == null) {
        c.setPosition(columns.size());
      }
      columns.put(c.getName(), new Column(this, c));
      c.setTable(this);
    }
    return this;
  }

  public TableMetadata alterColumn(Column column) {
    return this.alterColumn(column.getName(), column);
  }

  public TableMetadata alterColumn(String name, Column column) {
    // retain position
    if (column.getPosition() == null) {
      column.setPosition(columns.get(name).getPosition());
    }
    // remove the old
    columns.remove(name);
    // add the new
    columns.put(column.getName(), new Column(this, column));
    column.setTable(this);
    return this;
  }

  public void dropColumn(String name) {
    if (getPrimaryKeys().contains(name)) {
      throw new MolgenisException("Remove column failed: Column is primary key");
    }
    if (columns.get(name) == null) {
      throw new MolgenisException("Remove column failed: Column '" + name + "' unknown");
    }
    columns.remove(name);
  }

  public String getInheritName() {
    return this.inheritName;
  }

  public List<String> getAllInheritNames() {
    List<String> result = new ArrayList<>();
    result.add(this.getTableName());
    if (getInheritName() != null) {
      result.addAll(requireInheritedTable().getAllInheritNames());
    }
    return result;
  }

  public TableMetadata setInheritName(String otherTable) {
    this.inheritName = otherTable;
    return this;
  }

  public TableMetadata getInheritedTable() {
    if (inheritName != null && getSchema() != null) {
      if (getImportSchema() != null && getSchema().getSchemaMetadataProvider() != null) {
        SchemaMetadata importedSchema;
        try {
          importedSchema =
              getSchema().getSchemaMetadataProvider().getSchemaMetadata(getImportSchema());
        } catch (MolgenisException e) {
          throw new MolgenisException(cannotInheritMessage() + schemaNotFoundReason());
        }

        TableMetadata tableMetadata = importedSchema.getTableMetadata(inheritName);
        if (tableMetadata == null) {
          throw new MolgenisException(cannotInheritMessage() + parentTableNotFoundReason());
        }
        return tableMetadata;
      } else {
        return getSchema().getTableMetadata(inheritName);
      }
    }
    return null;
  }

  public boolean isSubclass() {
    return getInheritedTable() != null;
  }

  public TableMetadata requireInheritedTable() {
    TableMetadata inheritedTable = getInheritedTable();
    if (inheritedTable == null) {
      throw new MolgenisException(cannotInheritMessage() + unresolvedParentReason());
    }
    return inheritedTable;
  }

  private String unresolvedParentReason() {
    if (getImportSchema() != null) {
      return schemaNotFoundReason();
    }
    return NOT_FOUND_WITH_REF_SCHEMA_HINT;
  }

  private String schemaNotFoundReason() {
    return "schema " + getImportSchema() + " not found or permission denied.";
  }

  private String parentTableNotFoundReason() {
    return "table "
        + inheritName
        + " not found in schema "
        + getImportSchema()
        + " or permission denied.";
  }

  private String cannotInheritMessage() {
    return "Table '"
        + qualifiedTableName()
        + "' cannot inherit table '"
        + qualifiedInheritName()
        + "': ";
  }

  private String qualifiedInheritName() {
    if (getImportSchema() != null) {
      return getImportSchema() + "." + inheritName;
    }
    return inheritName;
  }

  protected String qualifiedTableName() {
    if (getSchema() != null && getSchemaName() != null) {
      return getSchemaName() + "." + getTableName();
    }
    return getTableName();
  }

  @Override
  public String toString() {
    StringBuilder builder = new StringBuilder();
    String name = getTableName();
    if (getInheritName() != null) {
      if (getImportSchema() != null) {
        name += " extends " + getImportSchema() + "." + getInheritName();
      } else {
        name += " extends " + getInheritName();
      }
    }
    builder.append("TABLE(").append(name).append("){");
    for (Column c : getColumns()) {
      builder.append("\n\t").append(c.toString());
    }
    builder.append("\n}");
    return builder.toString();
  }

  public void clearCache() {
    columns = new LinkedHashMap<>();
    inheritName = null;
    importSchema = null;
  }

  public boolean exists() {
    return !getColumns().isEmpty();
  }

  public TableMetadata removeInherit() {
    this.inheritName = null;
    return this;
  }

  public String getSchemaName() {
    if (getSchema() == null) {
      throw new MolgenisException("Table '" + getTableName() + "' is not attached to a schema");
    }
    return getSchema().getName();
  }

  public List<Column> getPrimaryKeyColumns() {
    return getKey(1);
  }

  public String getRowLabelTemplate() {
    return getPrimaryKeyColumns().stream()
        .flatMap(
            pk ->
                pk.isReference()
                    ? pk.getReferences().stream()
                        .filter(ref -> !ref.isOverlapping())
                        .map(
                            ref ->
                                "${"
                                    + pk.getIdentifier()
                                    + "."
                                    + String.join(".", ref.getPath())
                                    + "}")
                    : Stream.of("${" + pk.getIdentifier() + "}"))
        .collect(Collectors.joining(" "));
  }

  public List<Column> getKey(int key) {
    List<Column> keyColumns = new ArrayList<>();
    for (Column c : getStoredColumns()) {
      if (c.getKey() == key) {
        keyColumns.add(c);
      }
    }
    return keyColumns;
  }

  public List<Field<?>> getKeyFields(int key) {
    // references might be overlapping so need to deduplicate via this map
    Map<String, Field<?>> result = new LinkedHashMap<>();
    for (Column c : getKey(key)) {
      if (c.isReference()) {
        for (Reference ref : c.getReferences()) {
          result.put(ref.getColumnName(), ref.getJooqField());
        }
      } else {
        result.put(c.getName(), c.getJooqField());
      }
    }
    return new ArrayList<>(result.values());
  }

  public Map<Integer, List<String>> getKeys() {
    Map<Integer, List<String>> keys = new LinkedHashMap<>();
    for (Column c : getStoredColumns()) {
      if (c.getKey() > 0) {
        if (keys.get(c.getKey()) == null) {
          keys.put(c.getKey(), new ArrayList<>());
        }
        keys.get(c.getKey()).add(c.getName());
      }
    }
    return keys;
  }

  public void removeKey(int key) {
    for (Column c : this.getStoredColumns()) {
      if (c.getKey() == key) {
        c.removeKey();
      }
    }
  }

  public Column getLocalColumn(String name) {
    return columns.get(name);
  }

  public org.jooq.Table<Record> getJooqTable() {
    return DSL.table(name(getSchemaName(), getTableName()));
  }

  public List<Field<?>> getPrimaryKeyFields() {
    return getKeyFields(1);
  }

  public String getImportSchema() {
    return importSchema;
  }

  public TableMetadata setImportSchema(String importSchema) {
    this.importSchema = importSchema;
    return this;
  }

  public String getOldName() {
    return oldName;
  }

  public TableMetadata setOldName(String oldName) {
    this.oldName = oldName;
    return this;
  }

  public boolean isDrop() {
    return drop;
  }

  public void drop() {
    this.drop = true;
  }

  public TableMetadata alterName(String name) {
    this.tableName = validateName(tableName);
    return this;
  }

  @Override
  @SuppressWarnings(
      "PMD.OverrideBothEqualsAndHashCodeOnComparable") // sorted by name, equality stays
  // identity-based
  public int compareTo(Object o) {
    if (o instanceof TableMetadata metadata) {
      return getTableName().compareTo(metadata.getTableName());
    }
    return 0;
  }

  public List<Column> getColumnsWithoutMetadata() {
    return getColumns().stream().filter(c -> !c.isSystemColumn()).collect(Collectors.toList());
  }

  public TableType getTableType() {
    return tableType;
  }

  public TableMetadata setTableType(TableType tableType) {
    this.tableType = tableType;
    return this;
  }

  @Nullable
  public String[] getIndexes() {
    return indexes;
  }

  public TableMetadata setIndexes(String... indexes) {
    this.indexes =
        indexes == null
            ? null
            : stream(indexes)
                .filter(entry -> entry != null && !entry.isBlank())
                .map(String::trim)
                .toArray(String[]::new);
    return this;
  }

  /** The entries of the indexes property, each a list of column names in order. */
  public List<List<String>> getIndexEntries() {
    if (indexes == null) {
      return List.of();
    }
    List<List<String>> entries = new ArrayList<>();
    for (String entry : indexes) {
      List<String> names =
          stream(entry.split(",")).map(String::trim).filter(n -> !n.isEmpty()).toList();
      if (names.size() < 2) {
        throw new MolgenisException(
            "indexes of table "
                + tableName
                + ": entry '"
                + entry
                + "' needs at least one dimension and the column that leads to the base table");
      }
      entries.add(names);
    }
    return entries;
  }

  /** Renames the column in every indexes entry. Returns whether the property changed. */
  public boolean renameColumnInIndexes(String oldName, String newName) {
    List<List<String>> entries = getIndexEntries();
    if (entries.stream().noneMatch(entry -> entry.contains(oldName))) {
      return false;
    }
    setIndexes(
        entries.stream()
            .map(entry -> entry.stream().map(n -> n.equals(oldName) ? newName : n).toList())
            .map(entry -> String.join(",", entry))
            .toArray(String[]::new));
    return true;
  }

  /** Removes every indexes entry that names the column, and returns the removed entries. */
  public List<String> removeColumnFromIndexes(String columnName) {
    List<List<String>> entries = getIndexEntries();
    List<String> removed =
        entries.stream()
            .filter(entry -> entry.contains(columnName))
            .map(entry -> String.join(",", entry))
            .toList();
    if (!removed.isEmpty()) {
      setIndexes(
          entries.stream()
              .filter(entry -> !entry.contains(columnName))
              .map(entry -> String.join(",", entry))
              .toArray(String[]::new));
    }
    return removed;
  }

  /** The database columns behind the named columns, in order, each once. */
  public List<String> getIndexDatabaseColumns(List<String> columnNames) {
    Set<String> result = new LinkedHashSet<>();
    for (String columnName : columnNames) {
      Column stored =
          getStoredColumns().stream()
              .filter(column -> column.getName().equals(columnName))
              .findFirst()
              .orElseThrow(
                  () ->
                      new MolgenisException(
                          "indexes of table %s: '%s' is not a column stored in this table"
                              .formatted(tableName, columnName)));
      stored.getCompositeFields().forEach(field -> result.add(field.getName()));
    }
    return new ArrayList<>(result);
  }

  public String getLabel() {
    if (this.getLabels().get("en") != null && !"".equals(this.getLabels().get("en").trim())) {
      return this.getLabels().get("en");
    } else {
      return Column.capitalize(this.getTableName());
    }
  }

  public String getDescription() {
    if (this.getDescriptions().get("en") != null
        && !"".equals(this.getDescriptions().get("en").trim())) {
      return this.getDescriptions().get("en");
    } else {
      return null;
    }
  }

  public List<Column> getColumnsIncludingSubclasses() {
    // get all tables in current schema that inherit this
    List<Column> result = new ArrayList<>();
    result.addAll(this.getColumns());
    result.addAll(getColumnsFromSubclasses());
    return result;
  }

  public List<Column> getColumnsIncludingSubclassesExcludingHeadings() {
    return getColumnsIncludingSubclasses().stream().filter(c -> !c.isHeading()).toList();
  }

  private List<Column> getColumnsFromSubclasses() {
    List<Column> result = new ArrayList<>();
    for (TableMetadata table : getSubclassTables()) {
      result.addAll(table.getLocalColumns());
      result.addAll(table.getColumnsFromSubclasses());
    }
    return result;
  }

  public Column getColumnByNameIncludingSubclasses(String columnName) {
    return getColumnsIncludingSubclasses().stream()
        .filter(c -> c.getName().equals(columnName))
        .findFirst()
        .orElseGet(() -> null);
  }

  public Column getColumnByIdIncludingSubclasses(String columnId) {
    return getColumnsIncludingSubclasses().stream()
        .filter(c -> c.getIdentifier().equals(columnId))
        .findFirst()
        .orElseGet(() -> null);
  }

  public List<TableMetadata> getSubclassTables() {
    List<TableMetadata> result = new ArrayList<>();
    for (TableMetadata table : getSchema().getTables()) {
      if (this.getTableName().equals(table.getInheritName())) {
        result.add(table);
        result.addAll(table.getSubclassTables());
      }
    }
    return result;
  }

  public TableMetadata getRootTable() {
    TableMetadata table = this;
    while (table.getInheritName() != null) {
      table = table.requireInheritedTable();
    }
    return table;
  }

  public List<TableMetadata> getInheritanceTree() {
    List<TableMetadata> result = new ArrayList<>();
    result.add(this);
    result.addAll(getSubclassTables());
    return result;
  }
}
