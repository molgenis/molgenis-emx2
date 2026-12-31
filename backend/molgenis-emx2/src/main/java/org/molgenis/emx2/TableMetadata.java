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
  // parent table names (supports multiple/diamond inheritance); empty if no parents
  private List<String> inheritNames = new ArrayList<>();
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
      this.inheritNames = new ArrayList<>(metadata.getInheritNames());
      this.importSchema = metadata.getImportSchema();
      this.semantics = metadata.getSemantics();
      this.profiles = metadata.getProfiles();
      this.tableType = metadata.getTableType();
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

    for (TableMetadata parent : getInheritedTables()) {
      // we create copies so we don't need worry on changes
      for (Column col : parent.getColumns()) {
        if (col.isSystemColumn()) {
          meta.putIfAbsent(col.getName(), col);
          // sorting of external schema is seperate from internal schema
        } else if (!Objects.equals(col.getTable().getSchemaName(), getSchemaName())) {
          external.putIfAbsent(col.getName(), col);
        } else {
          internal.putIfAbsent(col.getName(), col);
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
    for (Column column : getColumnsIncludingModules()) {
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

  private Set<String> allParentColumnNames() {
    Set<String> result = new HashSet<>();
    for (TableMetadata parent : requireInheritedTables()) {
      result.addAll(parent.getColumnNames());
    }
    return result;
  }

  public List<Column> getNonInheritedColumns() {
    if (getInheritNames().isEmpty() || this.columns.isEmpty()) {
      return new ArrayList<>(this.columns.values());
    }
    Set<String> parentColumnNames = allParentColumnNames();
    return this.columns.values().stream()
        .filter(c -> !parentColumnNames.contains(c.getName()))
        .collect(Collectors.toList());
  }

  public List<Column> getStoredColumns() {
    return getLocalColumns().stream()
        .filter(c -> !c.isHeading() && !c.isRefback())
        .collect(Collectors.toList());
  }

  public List<Column> getLocalColumns() {
    Map<String, Column> result = new LinkedHashMap<>();
    // get primary key from parents, always first (shared root PK, deduplicated across parents)
    for (TableMetadata parent : getInheritedTables()) {
      for (Column pkey : parent.getPrimaryKeyColumns()) {
        // rewrite metadata to point to current table instead of parent table
        result.computeIfAbsent(pkey.getName(), name -> new Column(pkey).setTable(this));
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
    if (!getInheritNames().isEmpty()) {
      Set<String> parentColumnNames = allParentColumnNames();
      return getColumnNames().stream()
          .filter(name -> !parentColumnNames.contains(name))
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
    for (TableMetadata parent : getInheritedTables()) {
      Column col = parent.getColumn(name);
      if (col != null) {
        return new Column(col.getTable(), col);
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
    if (column == null) {
      for (TableMetadata parent : getInheritedTables()) {
        column = parent.getColumnByIdentifier(identifier);
        if (column != null) {
          break;
        }
      }
    }
    return column;
  }

  public TableMetadata add(Column... column) {
    for (Column c : column) {
      for (TableMetadata parent : getInheritedTables()) {
        if (parent.getColumn(c.getName()) != null && !c.isPrimaryKey()) {
          throw new MolgenisException(
              "Cannot add column '"
                  + getTableName()
                  + "."
                  + c.getName()
                  + "': exists in extended table '"
                  + parent.getTableName()
                  + "'");
        }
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

  /** Convenience singular accessor: name of the first (primary) parent, or null if none. */
  public String getInheritName() {
    return inheritNames.isEmpty() ? null : inheritNames.get(0);
  }

  public List<String> getInheritNames() {
    return Collections.unmodifiableList(inheritNames);
  }

  public List<String> getAllInheritNames() {
    List<String> result = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    Set<String> onStack = new LinkedHashSet<>();
    collectAllInheritNames(result, seen, onStack);
    return result;
  }

  private void collectAllInheritNames(List<String> result, Set<String> seen, Set<String> onStack) {
    if (!onStack.add(getTableName())) {
      throw new MolgenisException(
          "Cyclic inheritance detected for table '" + getTableName() + "'. Cycle path: " + onStack);
    }
    if (seen.add(getTableName())) {
      result.add(getTableName());
    }
    for (TableMetadata parent : requireInheritedTables()) {
      parent.collectAllInheritNames(result, seen, onStack);
    }
    onStack.remove(getTableName());
  }

  /** Convenience singular setter: replaces all parents with (at most) this one. */
  public TableMetadata setInheritName(String otherTable) {
    return setInheritNames(otherTable == null ? List.of() : List.of(otherTable));
  }

  public TableMetadata setInheritNames(String... names) {
    return setInheritNames(names == null ? List.of() : List.of(names));
  }

  public TableMetadata setInheritNames(List<String> names) {
    // copy before clearing: 'names' can be a live view of this.inheritNames
    List<String> namesCopy = names == null ? List.of() : new ArrayList<>(names);
    inheritNames.clear();
    for (String name : namesCopy) {
      if (name != null && !inheritNames.contains(name)) {
        inheritNames.add(name);
      }
    }
    return this;
  }

  /** Convenience singular accessor: the first (primary) resolved parent, or null if none. */
  public TableMetadata getInheritedTable() {
    if (inheritNames.isEmpty()) {
      return null;
    }
    return resolveParentTable(inheritNames.get(0));
  }

  public boolean isSubclass() {
    return getInheritedTable() != null;
  }

  public TableMetadata requireInheritedTable() {
    TableMetadata inheritedTable = getInheritedTable();
    if (inheritedTable == null) {
      throw new MolgenisException(
          cannotInheritMessage(getInheritName()) + unresolvedParentReason());
    }
    return inheritedTable;
  }

  public List<TableMetadata> getInheritedTables() {
    if (inheritNames.isEmpty()) {
      return Collections.emptyList();
    }
    List<TableMetadata> result = new ArrayList<>();
    for (String parentName : inheritNames) {
      TableMetadata parent = resolveParentTable(parentName);
      if (parent != null) {
        result.add(parent);
      }
    }
    return result;
  }

  public List<TableMetadata> requireInheritedTables() {
    List<TableMetadata> result = new ArrayList<>();
    for (String parentName : inheritNames) {
      TableMetadata parent = resolveParentTable(parentName);
      if (parent == null) {
        throw new MolgenisException(cannotInheritMessage(parentName) + unresolvedParentReason());
      }
      result.add(parent);
    }
    return result;
  }

  private TableMetadata resolveParentTable(String parentName) {
    if (getSchema() == null) {
      return null;
    }
    // a detached schema (as built for /api/profiles) has no provider, so look the parent up locally
    if (getImportSchema() == null || getSchema().getSchemaMetadataProvider() == null) {
      return getSchema().getTableMetadata(parentName);
    }

    SchemaMetadata importedSchema;
    try {
      importedSchema = getSchema().getSchemaMetadataProvider().getSchemaMetadata(getImportSchema());
    } catch (MolgenisException e) {
      throw new MolgenisException(cannotInheritMessage(parentName) + schemaNotFoundReason());
    }

    TableMetadata parent = importedSchema.getTableMetadata(parentName);
    if (parent == null) {
      throw new MolgenisException(
          cannotInheritMessage(parentName) + parentTableNotFoundReason(parentName));
    }
    return parent;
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

  private String parentTableNotFoundReason(String parentName) {
    return "table "
        + parentName
        + " not found in schema "
        + getImportSchema()
        + " or permission denied.";
  }

  private String cannotInheritMessage(String parentName) {
    return "Table '"
        + qualifiedTableName()
        + "' cannot inherit table '"
        + qualifiedInheritName(parentName)
        + "': ";
  }

  private String qualifiedInheritName(String parentName) {
    if (getImportSchema() != null) {
      return getImportSchema() + "." + parentName;
    }
    return parentName;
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
    List<String> parents = getInheritNames();
    if (!parents.isEmpty()) {
      if (getImportSchema() != null) {
        name +=
            " extends "
                + parents.stream()
                    .map(p -> getImportSchema() + "." + p)
                    .collect(Collectors.joining(", "));
      } else {
        name += " extends " + String.join(", ", parents);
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
    inheritNames = new ArrayList<>();
    importSchema = null;
  }

  public boolean exists() {
    return !getColumns().isEmpty();
  }

  public TableMetadata removeInherit() {
    this.inheritNames.clear();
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
    // getSubclassTables() already recurses and dedups, so no need to recurse again here
    List<Column> result = new ArrayList<>();
    for (TableMetadata subclass : getSubclassTables()) {
      result.addAll(subclass.getLocalColumns());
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
    if (getSchema() == null) {
      return Collections.emptyList();
    }
    List<TableMetadata> result = new ArrayList<>();
    Set<String> emitted = new LinkedHashSet<>();
    collectSubclassTablesDeduped(result, emitted);
    return result;
  }

  private void collectSubclassTablesDeduped(List<TableMetadata> result, Set<String> emitted) {
    if (getSchema() == null) {
      return;
    }
    for (TableMetadata table : getSchema().getTables()) {
      if (table.getTableType() != TableType.MODULE
          && table.getInheritNames().contains(getTableName())
          && emitted.add(table.getTableName())) {
        result.add(table);
        table.collectSubclassTablesDeduped(result, emitted);
      }
    }
  }

  /** The module tables of this table's root, a module always after the module it extends. */
  public List<TableMetadata> getModuleTables() {
    if (getSchema() == null) {
      return Collections.emptyList();
    }
    TableMetadata root = getRootTable();
    return root.getSchema().getTables().stream()
        .filter(table -> table.getTableType() == TableType.MODULE)
        .filter(table -> table.getRootTable().getTableName().equals(root.getTableName()))
        .sorted(Comparator.comparingInt(table -> table.getAncestorsRootFirst().size()))
        .toList();
  }

  /** The named modules and the modules they extend, a module always after the module it extends. */
  public List<TableMetadata> getModuleTables(Collection<String> names) {
    List<TableMetadata> modules = getModuleTables();
    Set<String> active = new HashSet<>();
    for (TableMetadata module : modules) {
      if (names.contains(module.getTableName())) {
        active.add(module.getTableName());
        module.getAncestorsRootFirst().forEach(ancestor -> active.add(ancestor.getTableName()));
      }
    }
    return modules.stream().filter(module -> active.contains(module.getTableName())).toList();
  }

  /** The columns of the module tables, which a root or subclass row reads and writes as its own. */
  public List<Column> getColumnsOfModules() {
    if (getTableType() == TableType.MODULE) {
      return List.of();
    }
    return getModuleTables().stream()
        .flatMap(module -> module.getNonInheritedColumns().stream())
        .filter(column -> !column.isHeading())
        .toList();
  }

  /** The columns a row of this table has: its own, inherited ones and those of module tables. */
  public List<Column> getColumnsIncludingModules() {
    return Stream.concat(getColumns().stream(), getColumnsOfModules().stream()).toList();
  }

  public List<Column> getColumnsIncludingSubclassesAndModulesExcludingHeadings() {
    return Stream.concat(
            getColumnsIncludingSubclassesExcludingHeadings().stream(),
            getColumnsOfModules().stream())
        .toList();
  }

  /** The columns of type MODULE or MODULE_ARRAY, in which a row selects its modules. */
  public List<Column> getModuleColumns() {
    return getColumns().stream().filter(column -> column.getColumnType().isModule()).toList();
  }

  /**
   * Root of the inheritance graph. With multiple parents (diamond inheritance) all parents must
   * resolve to the same root; otherwise the inheritance graph is invalid.
   */
  public TableMetadata getRootTable() {
    if (getInheritNames().isEmpty()) {
      return this;
    }
    List<TableMetadata> parents = requireInheritedTables();
    Map<String, TableMetadata> roots = new LinkedHashMap<>();
    for (TableMetadata parent : parents) {
      TableMetadata root = parent.getRootTable();
      roots.put(root.getTableName(), root);
    }
    if (roots.size() > 1) {
      throw new MolgenisException(
          "Inheritance graph for table '"
              + getTableName()
              + "' has multiple roots: "
              + roots.keySet()
              + ". All parents must share a single common root.");
    }
    return roots.values().iterator().next();
  }

  /** All ancestors of this table, root first, deduplicated (needed for diamond inheritance). */
  public List<TableMetadata> getAncestorsRootFirst() {
    List<TableMetadata> result = new ArrayList<>();
    Set<String> visited = new LinkedHashSet<>();
    visited.add(getTableName());
    gatherAncestorsPostOrder(this, result, visited);
    return result;
  }

  private static void gatherAncestorsPostOrder(
      TableMetadata table, List<TableMetadata> result, Set<String> visited) {
    for (TableMetadata parent : table.getInheritedTables()) {
      if (visited.add(parent.getTableName())) {
        gatherAncestorsPostOrder(parent, result, visited);
        result.add(parent);
      }
    }
  }

  /**
   * Validates the inheritance graph of this table: cyclic inheritance, a single common root, and no
   * column name defined by more than one ancestor.
   */
  public void validateInheritance() {
    validateModuleInheritance();
    getAllInheritNames();
    getRootTable();
    Map<String, String> ownerByColumn = new LinkedHashMap<>();
    for (TableMetadata parent : getAncestorsRootFirst()) {
      for (Column col : parent.getNonInheritedColumns()) {
        if (col.isPrimaryKey()) {
          continue;
        }
        String previousOwner = ownerByColumn.put(col.getName(), parent.getTableName());
        if (previousOwner != null && !previousOwner.equals(parent.getTableName())) {
          throw new MolgenisException(
              "Cannot inherit in table '"
                  + getTableName()
                  + "': column '"
                  + col.getName()
                  + "' exists in multiple parents ('"
                  + previousOwner
                  + "' and '"
                  + parent.getTableName()
                  + "'). Column names must be unique across all parents.");
        }
      }
    }
  }

  private void validateModuleInheritance() {
    if (getTableType() == TableType.MODULE) {
      boolean sameSchema = getImportSchema() == null || getImportSchema().equals(getSchemaName());
      if (inheritNames.size() != 1 || !sameSchema) {
        throw new MolgenisException(
            "Table '"
                + getTableName()
                + "' is a module and must extend exactly one table of its own schema: the root or a"
                + " module");
      }
      TableMetadata parent = requireInheritedTables().get(0);
      if (parent.getTableType() != TableType.MODULE && !parent.getInheritNames().isEmpty()) {
        throw new MolgenisException(
            "Table '"
                + getTableName()
                + "' is a module and cannot extend subclass '"
                + parent.getTableName()
                + "': extend the root or a module");
      }
    } else if (requireInheritedTables().stream()
        .anyMatch(parent -> parent.getTableType() == TableType.MODULE)) {
      throw new MolgenisException(
          "Table '" + getTableName() + "' cannot extend a module: only a module can");
    }
  }

  public List<TableMetadata> getInheritanceTree() {
    List<TableMetadata> result = new ArrayList<>();
    result.add(this);
    result.addAll(getSubclassTables());
    return result;
  }
}
