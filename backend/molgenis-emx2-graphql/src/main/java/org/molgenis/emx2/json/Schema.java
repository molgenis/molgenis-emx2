package org.molgenis.emx2.json;

import static org.molgenis.emx2.Constants.MOLGENIS_JWT_SHARED_SECRET;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.*;
import java.util.stream.Collectors;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;

public class Schema {

  private String name;
  private List<Table> tables = new ArrayList<>();
  private List<Setting> settings = new ArrayList<>();

  public Schema() {
    // for json serialization
  }

  public Schema(SchemaMetadata schema) {
    this(schema, false);
  }

  public Schema(SchemaMetadata schema, boolean minimal) {
    this.name = schema.getName();
    this.settings =
        schema.getSettings().entrySet().stream()
            .filter(entry -> !MOLGENIS_JWT_SHARED_SECRET.equals(entry.getKey()))
            .map(entry -> new Setting(entry.getKey(), entry.getValue()))
            .toList();
    List<TableMetadata> list = new ArrayList<>();
    list.addAll(schema.getTables());
    // deterministic order is important for all kinds of comparisons
    Collections.sort(list);
    // add these tables
    for (TableMetadata t : list) {
      tables.add(new Table(t, minimal));
    }
  }

  public SchemaMetadata getSchemaMetadata() {
    SchemaMetadata s = new SchemaMetadata();
    if (name != null) {
      s.setName(name);
    }
    s.setSettings(
        this.settings.stream()
            .filter(d -> d.value() != null)
            .collect(Collectors.toMap(Setting::key, Setting::value)));
    for (Table t : this.tables) {
      TableMetadata tm = s.create(table(t.getName()));
      tm.setImportSchema(t.getInheritSchemaName());
      tm.setInheritNames(parentNames(t));
      tm.setSettings(
          t.getSettings().stream()
              .filter(d -> d.value() != null)
              .collect(Collectors.toMap(Setting::key, Setting::value)));
      tm.setOldName(t.getOldName());
      if (t.getTableType() != null) {
        tm.setTableType(t.getTableType());
      }
      if (t.getDrop()) {
        tm.drop();
      }
      tm.setSemantics(t.getSemantics());
      tm.setLabels(
          t.getLabels().stream()
              .filter(d -> d.value() != null)
              .collect(Collectors.toMap(LanguageValue::locale, LanguageValue::value)));
      tm.setDescriptions(
          t.getDescriptions().stream()
              .filter(d -> d.value() != null)
              .collect(Collectors.toMap(LanguageValue::locale, LanguageValue::value)));
      for (Column c : t.getColumns()) {
        // skip top of form, and we remove clearly inherited columns here
        if (!Constants.MG_TOP_OF_FORM.equals(c.getName()) && !c.isInherited()) {
          org.molgenis.emx2.Column cm = c.getColumnMetadata(tm);
          tm.add(cm);
        }
      }
      tm.setTableType(t.getTableType());
    }
    return s;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  private static List<String> parentNames(Table table) {
    if (table.getInheritNames().isEmpty() && table.getInheritName() != null) {
      return List.of(table.getInheritName());
    }
    return table.getInheritNames();
  }

  public List<Table> getTables() {
    return tables;
  }

  public void setTables(List<Table> tables) {
    this.tables = tables;
  }

  public List<Setting> getSettings() {
    return settings;
  }

  public void setSettings(List<Setting> settings) {
    this.settings = settings;
  }

  @Override
  public boolean equals(Object o) {
    if (o == null || getClass() != o.getClass()) return false;
    Schema schema = (Schema) o;
    return Objects.equals(name, schema.name)
        && Objects.equals(tables, schema.tables)
        && Objects.equals(settings, schema.settings);
  }

  @Override
  public int hashCode() {
    return Objects.hash(name, tables, settings);
  }

  @Override
  public String toString() {
    return "Schema{"
        + "name='"
        + name
        + '\''
        + ", tables="
        + tables
        + ", settings="
        + settings
        + '}';
  }
}
