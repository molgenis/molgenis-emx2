package org.molgenis.emx2.json;

import static java.util.Arrays.stream;
import static org.molgenis.emx2.utils.TypeUtils.convertToPascalCase;

import java.util.*;
import org.molgenis.emx2.*;

public class Table {
  private String schemaId;
  private String name;
  private String label;
  private String rowLabelTemplate;
  private String description;
  private String oldName;
  private boolean drop;
  private String[] pkey;
  private String inheritId;
  private String inheritName;
  private List<String> inheritNames = new ArrayList<>();
  private String inheritSchemaName;
  private List<LanguageValue> labels = new ArrayList<>();
  private List<LanguageValue> descriptions = new ArrayList<>();
  private Collection<String[]> unique = new ArrayList<>();
  private List<Column> columns = new ArrayList<>();
  private List<Setting> settings = new ArrayList<>();
  private String[] semantics;
  private String[] profiles = null;
  private String id;
  private TableType tableType;

  public Table() {
    // for json serialisation
  }

  public Table(TableMetadata tableMetadata) {
    this(tableMetadata, false);
  }

  public Table(TableMetadata tableMetadata, boolean minimal) {
    this.schemaId = tableMetadata.getSchemaName();
    this.name = tableMetadata.getTableName();
    this.label = tableMetadata.getLabel();
    if (tableMetadata.getSchema().getSchemaMetadataProvider() != null) {
      this.rowLabelTemplate = tableMetadata.getRowLabelTemplate();
    }
    this.description = tableMetadata.getDescription();
    this.labels =
        tableMetadata.getLabels().entrySet().stream()
            .filter(entry -> entry.getValue() != null && !entry.getValue().trim().isEmpty())
            .map(entry -> new LanguageValue(entry.getKey(), entry.getValue()))
            .toList();
    this.id = tableMetadata.getIdentifier();
    this.drop = tableMetadata.isDrop();
    this.oldName = tableMetadata.getOldName();
    if (tableMetadata.getInheritName() != null) {
      this.inheritId = convertToPascalCase(tableMetadata.getInheritName());
      this.inheritName = tableMetadata.getInheritName();
      this.inheritNames = List.copyOf(tableMetadata.getInheritNames());
      this.inheritSchemaName = tableMetadata.getImportSchema();
    }
    this.descriptions =
        tableMetadata.getDescriptions().entrySet().stream()
            .filter(entry -> entry.getValue() != null && !entry.getValue().trim().isEmpty())
            .map(entry -> new LanguageValue(entry.getKey(), entry.getValue()))
            .toList();
    this.semantics =
        tableMetadata.getSemantics() == null
            ? null
            : stream(tableMetadata.getSemantics()).map(Semantic::toString).toArray(String[]::new);
    this.settings =
        tableMetadata.getSettings().entrySet().stream()
            .map(entry -> new Setting(entry.getKey(), entry.getValue()))
            .toList();
    String currentSectionId = Constants.MG_TOP_OF_FORM; // default first section
    String currentHeadingId = null;
    for (org.molgenis.emx2.Column column : tableMetadata.getColumns()) {
      if (column.getColumnType().equals(ColumnType.SECTION)) {
        currentSectionId = column.getIdentifier();
        currentHeadingId = null;
      } else if (column.getColumnType().equals(ColumnType.HEADING)) {
        currentHeadingId = column.getIdentifier();
      }
      Column jsonColumn = new Column(column, tableMetadata, minimal);
      jsonColumn.setHeading(currentHeadingId);
      jsonColumn.setSection(currentSectionId);
      this.columns.add(jsonColumn);
    }
    // should always have a section as first column
    if (!this.columns.isEmpty()
        && !this.columns.getFirst().getColumnType().equals(ColumnType.SECTION)) {
      Column firstHeading = new Column();
      firstHeading.setId(Constants.MG_TOP_OF_FORM);
      firstHeading.setName(Constants.MG_TOP_OF_FORM);
      firstHeading.setLabel("_top");
      firstHeading.setColumnType(ColumnType.SECTION);
      firstHeading.setSection(Constants.MG_TOP_OF_FORM);
      firstHeading.setTable(this.name);
      this.columns.addFirst(firstHeading);
    }
    this.tableType = tableMetadata.getTableType();
    this.profiles = tableMetadata.getProfiles();
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getOldName() {
    return oldName;
  }

  public void setOldName(String oldName) {
    this.oldName = oldName;
  }

  public Collection<String[]> getUnique() {
    return unique;
  }

  public void setUnique(Collection<String[]> unique) {
    this.unique = unique;
  }

  public Collection<Column> getColumns() {
    return columns;
  }

  public void setColumns(List<Column> columns) {
    this.columns = columns;
  }

  public String[] getPkey() {
    return pkey;
  }

  public void setPkey(String[] pkey) {
    this.pkey = pkey;
  }

  public String getInheritId() {
    return inheritId;
  }

  public void setInheritId(String inheritId) {
    this.inheritId = inheritId;
  }

  public List<LanguageValue> getDescriptions() {
    return descriptions;
  }

  public void setDescriptions(List<LanguageValue> descriptions) {
    this.descriptions = descriptions;
  }

  public List<Setting> getSettings() {
    return settings;
  }

  public void setSettings(List<Setting> settings) {
    this.settings = settings;
  }

  public String[] getSemantics() {
    return semantics;
  }

  public void setSemantics(String[] semantics) {
    this.semantics = semantics;
  }

  public boolean getDrop() {
    return drop;
  }

  public void setDrop(boolean drop) {
    this.drop = drop;
  }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public TableType getTableType() {
    return tableType;
  }

  public void setTableType(TableType tableType) {
    this.tableType = tableType;
  }

  public List<LanguageValue> getLabels() {
    return labels;
  }

  public void setLabels(List<LanguageValue> labels) {
    this.labels = labels;
  }

  public String getInheritName() {
    return inheritName;
  }

  public void setInheritName(String inheritName) {
    this.inheritName = inheritName;
  }

  public List<String> getInheritNames() {
    return inheritNames;
  }

  public void setInheritNames(List<String> inheritNames) {
    this.inheritNames = Objects.requireNonNullElseGet(inheritNames, ArrayList::new);
  }

  public String getInheritSchemaName() {
    return inheritSchemaName;
  }

  public void setInheritSchemaName(String inheritSchemaName) {
    this.inheritSchemaName = inheritSchemaName;
  }

  public String getLabel() {
    return label;
  }

  public void setLabel(String label) {
    this.label = label;
  }

  public String getRowLabelTemplate() {
    return rowLabelTemplate;
  }

  public void setRowLabelTemplate(String rowLabelTemplate) {
    this.rowLabelTemplate = rowLabelTemplate;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public String[] getProfiles() {
    return profiles;
  }

  public void setProfiles(String[] profiles) {
    this.profiles = profiles;
  }

  public String getSchemaId() {
    return schemaId;
  }

  public void setSchemaId(String schemaId) {
    this.schemaId = schemaId;
  }

  @Override
  public boolean equals(Object o) {
    if (o == null || getClass() != o.getClass()) return false;
    Table table = (Table) o;
    return drop == table.drop
        && Objects.equals(schemaId, table.schemaId)
        && Objects.equals(name, table.name)
        && Objects.equals(label, table.label)
        && Objects.equals(description, table.description)
        && Objects.equals(oldName, table.oldName)
        && Objects.deepEquals(pkey, table.pkey)
        && Objects.equals(inheritId, table.inheritId)
        && Objects.equals(inheritName, table.inheritName)
        && Objects.equals(inheritNames, table.inheritNames)
        && Objects.equals(inheritSchemaName, table.inheritSchemaName)
        && Objects.equals(labels, table.labels)
        && Objects.equals(descriptions, table.descriptions)
        && Objects.equals(unique, table.unique)
        && Objects.equals(columns, table.columns)
        && Objects.equals(settings, table.settings)
        && Objects.deepEquals(semantics, table.semantics)
        && Objects.deepEquals(profiles, table.profiles)
        && Objects.equals(id, table.id)
        && tableType == table.tableType;
  }

  @Override
  public int hashCode() {
    return Objects.hash(
        schemaId,
        name,
        label,
        description,
        oldName,
        drop,
        Arrays.hashCode(pkey),
        inheritId,
        inheritName,
        inheritNames,
        inheritSchemaName,
        labels,
        descriptions,
        unique,
        columns,
        settings,
        Arrays.hashCode(semantics),
        Arrays.hashCode(profiles),
        id,
        tableType);
  }

  @Override
  public String toString() {
    return "Table{"
        + "schemaId='"
        + schemaId
        + '\''
        + ", name='"
        + name
        + '\''
        + ", label='"
        + label
        + '\''
        + ", description='"
        + description
        + '\''
        + ", oldName='"
        + oldName
        + '\''
        + ", drop="
        + drop
        + ", pkey="
        + Arrays.toString(pkey)
        + ", inheritId='"
        + inheritId
        + '\''
        + ", inheritName='"
        + inheritName
        + '\''
        + ", inheritNames="
        + inheritNames
        + ", inheritSchemaName='"
        + inheritSchemaName
        + '\''
        + ", labels="
        + labels
        + ", descriptions="
        + descriptions
        + ", unique="
        + unique
        + ", columns="
        + columns
        + ", settings="
        + settings
        + ", semantics="
        + Arrays.toString(semantics)
        + ", profiles="
        + Arrays.toString(profiles)
        + ", id='"
        + id
        + '\''
        + ", tableType="
        + tableType
        + '}';
  }
}
