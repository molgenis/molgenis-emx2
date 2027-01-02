package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.*;

/**
 * Sample has a composite key. Modules: Blood, Dna (extends Blood) and Tissue, selected in column
 * 'kind'.
 */
class TestModuleWrites {
  private static final String SCHEMA_NAME = TestModuleWrites.class.getSimpleName();
  private static final String SAMPLE = "Sample";
  private static final String BLOOD = "Blood";
  private static final String DNA = "Dna";
  private static final String TISSUE = "Tissue";

  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  private static Schema sampleSchema(ColumnType kindType) {
    database.dropSchemaIfExists(SCHEMA_NAME);
    Schema schema = database.createSchema(SCHEMA_NAME);
    SchemaMetadata model = new SchemaMetadata();
    model.create(
        table(
            SAMPLE,
            column("id").setPkey(),
            column("site").setPkey(),
            column("name"),
            column("kind", kindType)),
        module(BLOOD, SAMPLE, column("volume", INT), column("unit").setDefaultValue("ml")),
        module(DNA, BLOOD, column("purity", INT)),
        module(TISSUE, SAMPLE, column("organ")));
    schema.migrate(model);
    return schema;
  }

  private static TableMetadata module(String name, String parent, Column... columns) {
    TableMetadata result = table(name, columns).setTableType(TableType.MODULE);
    result.setInheritNames(parent);
    return result;
  }

  private static Row sample(String id, Object... nameValuePairs) {
    Row result = row("id", id, "site", "a");
    for (int i = 0; i < nameValuePairs.length; i += 2) {
      result.set((String) nameValuePairs[i], nameValuePairs[i + 1]);
    }
    return result;
  }

  private static List<String> idsIn(Schema schema, String tableName) {
    return schema.getTable(tableName).retrieveRows().stream()
        .map(r -> r.getString("id"))
        .sorted()
        .toList();
  }

  private static Row only(Schema schema, String tableName, String id) {
    return schema.getTable(tableName).retrieveRows().stream()
        .filter(r -> id.equals(r.getString("id")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no row " + id + " in " + tableName));
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void rowsOfOneBatchWriteOnlyTheModulesTheySelect(ColumnType type) {
    Schema schema = sampleSchema(type);

    int count =
        schema
            .getTable(SAMPLE)
            .insert(
                sample("blood", "kind", BLOOD, "volume", 1, "organ", "ignored"),
                sample("tissue", "kind", TISSUE, "organ", "skin"),
                sample("plain", "volume", 3));

    assertEquals(3, count);
    assertEquals(List.of("blood"), idsIn(schema, BLOOD));
    assertEquals(List.of("tissue"), idsIn(schema, TISSUE));
    assertEquals(1, only(schema, BLOOD, "blood").getInteger("volume"));
    assertEquals("skin", only(schema, TISSUE, "tissue").getString("organ"));
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void updateWithoutModuleColumnUsesTheStoredSelection(ColumnType type) {
    Schema schema = sampleSchema(type);
    Table samples = schema.getTable(SAMPLE);
    samples.insert(
        sample("blood", "kind", BLOOD, "volume", 1, "unit", "l"),
        sample("tissue", "kind", TISSUE, "organ", "skin"));

    int count =
        samples.update(
            sample("blood", "volume", 5),
            sample("tissue", "volume", 6),
            row("id", "missing", "site", "a", "volume", 7));

    assertEquals(2, count);
    assertEquals(5, only(schema, BLOOD, "blood").getInteger("volume"));
    assertEquals("l", only(schema, BLOOD, "blood").getString("unit"));
    assertEquals(List.of("blood"), idsIn(schema, BLOOD));
    assertEquals("skin", only(schema, TISSUE, "tissue").getString("organ"));
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void saveWithoutModuleColumnUsesTheStoredSelection(ColumnType type) {
    Schema schema = sampleSchema(type);
    Table samples = schema.getTable(SAMPLE);
    samples.insert(sample("blood", "kind", BLOOD, "volume", 1));

    samples.save(sample("blood", "volume", 5), sample("new", "volume", 6));

    assertEquals(BLOOD, only(schema, SAMPLE, "blood").getString("kind"));
    assertEquals(5, only(schema, BLOOD, "blood").getInteger("volume"));
    assertEquals(List.of("blood"), idsIn(schema, BLOOD));
  }

  @ParameterizedTest
  @CsvSource({"MODULE,update", "MODULE_ARRAY,update", "MODULE,save", "MODULE_ARRAY,save"})
  void switchingAModuleOffDeletesItsData(ColumnType type, String write) {
    Schema schema = sampleSchema(type);
    Table samples = schema.getTable(SAMPLE);
    samples.insert(
        sample("switched", "kind", BLOOD, "volume", 1), sample("kept", "kind", BLOOD, "volume", 2));
    Row change = sample("switched", "kind", TISSUE, "organ", "skin");

    if ("save".equals(write)) {
      samples.save(change);
    } else {
      samples.update(change);
    }

    assertEquals(List.of("kept"), idsIn(schema, BLOOD));
    assertEquals("skin", only(schema, TISSUE, "switched").getString("organ"));
  }

  @Test
  void switchingOffOneOfTwoModulesKeepsTheOther() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    Table samples = schema.getTable(SAMPLE);
    samples.insert(sample("1", "kind", "Blood,Tissue", "volume", 1, "organ", "skin"));

    samples.update(sample("1", "kind", TISSUE));

    assertTrue(idsIn(schema, BLOOD).isEmpty());
    assertEquals("skin", only(schema, TISSUE, "1").getString("organ"));
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void selectingAChildModuleAlsoSelectsItsParent(ColumnType type) {
    Schema schema = sampleSchema(type);
    Table samples = schema.getTable(SAMPLE);

    samples.insert(sample("1", "kind", DNA, "volume", 1, "purity", 2));
    samples.update(sample("1", "volume", 3));

    assertEquals(3, only(schema, BLOOD, "1").getInteger("volume"));
    assertEquals(2, only(schema, DNA, "1").getInteger("purity"));
    assertEquals(DNA, only(schema, SAMPLE, "1").getString("kind"));

    samples.update(sample("1", "kind", BLOOD));

    assertTrue(idsIn(schema, DNA).isEmpty());
    assertEquals(3, only(schema, BLOOD, "1").getInteger("volume"));
  }

  @Test
  void rulesOfAModuleColumnApplyOnlyWhenTheModuleIsSelected() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    TableMetadata blood = schema.getTable(BLOOD).getMetadata();
    blood.alterColumn(column("volume", INT).setRequired(true).setValidation("volume > 0"));
    blood.add(column("doubled", INT).setComputed("volume * 2"));
    Table samples = schema.getTable(SAMPLE);

    samples.insert(sample("plain", "volume", -1));
    Row withoutVolume = sample("1", "kind", BLOOD);
    Row negativeVolume = sample("1", "kind", BLOOD, "volume", -1);
    assertThrows(MolgenisException.class, () -> samples.insert(withoutVolume));
    assertThrows(MolgenisException.class, () -> samples.insert(negativeVolume));
    Row switchOnWithoutVolume = sample("plain", "kind", BLOOD);
    assertThrows(MolgenisException.class, () -> samples.update(switchOnWithoutVolume));

    samples.update(sample("plain", "kind", BLOOD, "volume", 4));

    Row stored = only(schema, BLOOD, "plain");
    assertEquals("ml", stored.getString("unit"));
    assertEquals(8, stored.getInteger("doubled"));

    Row negativeUpdate = sample("plain", "volume", -2);
    assertThrows(MolgenisException.class, () -> samples.update(negativeUpdate));
  }

  @Test
  void subclassRowsSelectModulesAndDeletingARowDeletesItsModuleData() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema.create(table("Left").setInheritNames(SAMPLE));
    schema.create(table("Right").setInheritNames(SAMPLE));
    schema.create(table("Both", column("note")).setInheritNames("Left", "Right"));
    Table samples = schema.getTable(SAMPLE);
    Table both = schema.getTable("Both");
    both.insert(
        sample("1", "kind", DNA, "volume", 1, "purity", 2),
        sample("2", "kind", TISSUE, "organ", "skin"));
    schema.getTable("Left").insert(sample("3", "kind", BLOOD, "volume", 3));

    both.update(sample("1", "note", "seen", "purity", 9));
    assertEquals(9, only(schema, DNA, "1").getInteger("purity"));

    both.update(sample("1", "kind", TISSUE, "organ", "liver"));
    assertTrue(idsIn(schema, DNA).isEmpty());
    assertEquals(List.of("3"), idsIn(schema, BLOOD));
    assertEquals(List.of("1", "2"), idsIn(schema, TISSUE));

    both.delete(sample("1"));
    samples.delete(sample("2"), sample("3"));
    assertTrue(idsIn(schema, TISSUE).isEmpty());
    assertTrue(idsIn(schema, BLOOD).isEmpty());
  }

  @ParameterizedTest
  @EnumSource(
      value = ColumnType.class,
      names = {"MODULE", "MODULE_ARRAY"})
  void withoutAllowedValuesEveryModuleOfTheRootCanBeSelected(ColumnType type) {
    Schema schema = sampleSchema(type);
    schema.create(module("Late", SAMPLE, column("late")));
    Table samples = schema.getTable(SAMPLE);

    samples.insert(sample("1", "kind", "Late", "late", "yes"));

    assertEquals("yes", only(schema, "Late", "1").getString("late"));
    Row unknown = sample("2", "kind", "Unknown");
    assertThrows(MolgenisException.class, () -> samples.insert(unknown));
  }

  @Test
  void allowedValuesLimitTheModulesButNotTheirParents() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema
        .getTable(SAMPLE)
        .getMetadata()
        .alterColumn(column("kind", MODULE_ARRAY).setAllowedValues(DNA));
    Table samples = schema.getTable(SAMPLE);

    samples.insert(sample("1", "kind", DNA, "volume", 1));

    assertEquals(1, only(schema, BLOOD, "1").getInteger("volume"));
    Row notListed = sample("2", "kind", TISSUE);
    assertThrows(MolgenisException.class, () -> samples.insert(notListed));
  }

  @Test
  void aGeneratedKeyIsSharedWithTheModuleRow() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema.create(table("Visit", column("id", AUTO_ID).setPkey(), column("kind", MODULE_ARRAY)));
    schema.create(module("Weighed", "Visit", column("weight", INT)));
    Table visits = schema.getTable("Visit");

    visits.insert(row("kind", "Weighed", "weight", 1));
    visits.save(row("kind", "Weighed", "weight", 2));

    assertEquals(idsIn(schema, "Visit"), idsIn(schema, "Weighed"));
    assertEquals(2, idsIn(schema, "Weighed").size());
  }

  @ParameterizedTest
  @ValueSource(strings = {"insert", "update", "save", "delete", "truncate"})
  void aModuleTableCannotBeWrittenDirectly(String write) {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema.getTable(SAMPLE).insert(sample("1", "kind", BLOOD, "volume", 1));
    Table blood = schema.getTable(BLOOD);

    Row existing = sample("1", "volume", 2);
    Row added = sample("2");
    Executable writeToModule =
        switch (write) {
          case "insert" -> () -> blood.insert(added);
          case "update" -> () -> blood.update(existing);
          case "save" -> () -> blood.save(added);
          case "delete" -> () -> blood.delete(existing);
          default -> blood::truncate;
        };

    MolgenisException error = assertThrows(MolgenisException.class, writeToModule);

    assertTrue(error.getMessage().contains("is a module"), error.getMessage());
    assertEquals(List.of("1"), idsIn(schema, BLOOD));
  }

  @Test
  void filesAndReferencesInAModuleSurviveLaterWrites() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema.create(table("Organ", column("code").setPkey()));
    schema.getTable("Organ").insert(row("code", "skin"));
    TableMetadata tissue = schema.getTable(TISSUE).getMetadata();
    tissue.add(column("source", REF).setRefTable("Organ"), column("report", FILE));
    Table samples = schema.getTable(SAMPLE);
    byte[] content = "report".getBytes(StandardCharsets.UTF_8);
    Row inserted = sample("1", "kind", TISSUE, "source", "skin");
    inserted.setBinary("report", new BinaryFileWrapper("text/plain", "report.txt", content));
    samples.insert(inserted);

    samples.update(sample("1", "name", "updated"));
    assertArrayEquals(content, storedReport(schema));

    samples.save(sample("1", "name", "saved", "source", "skin").keepFile("report"));

    Row stored = only(schema, TISSUE, "1");
    assertEquals("skin", stored.getString("source"));
    assertEquals("report.txt", stored.getString("report_filename"));
    assertArrayEquals(content, storedReport(schema));
  }

  private static byte[] storedReport(Schema schema) {
    return schema
        .getTable(TISSUE)
        .retrieveRows(Query.Option.INCLUDE_FILE_CONTENTS)
        .get(0)
        .getBinary("report_contents");
  }

  @Test
  void savingWithKeptFilesKeepsTheFilesOfEveryTableOfTheRow() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema.getTable(SAMPLE).getMetadata().add(column("photo", FILE));
    schema.getTable(BLOOD).getMetadata().add(column("slide", FILE));
    schema.getTable(TISSUE).getMetadata().add(column("report", FILE));
    schema.create(table("Biopsy", column("image", FILE)).setInheritNames(SAMPLE));
    Table biopsies = schema.getTable("Biopsy");
    Row inserted = sample("1", "kind", "Blood,Tissue");
    List<String> files = List.of("photo", "image", "slide", "report");
    files.forEach(file -> inserted.setBinary(file, textFile(file)));
    biopsies.insert(inserted);
    Row saved = sample("1", "name", "saved");
    files.forEach(saved::keepFile);

    biopsies.save(saved);

    assertFile(schema, "Biopsy", "photo");
    assertFile(schema, "Biopsy", "image");
    assertFile(schema, BLOOD, "slide");
    assertFile(schema, TISSUE, "report");
  }

  private static BinaryFileWrapper textFile(String content) {
    return new BinaryFileWrapper(
        "text/plain", content + ".txt", content.getBytes(StandardCharsets.UTF_8));
  }

  private static void assertFile(Schema schema, String tableName, String column) {
    Row stored = schema.getTable(tableName).retrieveRows(Query.Option.INCLUDE_FILE_CONTENTS).get(0);
    assertEquals(column + ".txt", stored.getString(column + "_filename"), column);
    assertArrayEquals(
        column.getBytes(StandardCharsets.UTF_8), stored.getBinary(column + "_contents"), column);
  }

  @ParameterizedTest
  @ValueSource(strings = {"insert", "update", "save"})
  void aModuleCannotBeNamedAsTableClass(String write) {
    Schema schema = sampleSchema(MODULE_ARRAY);
    Table samples = schema.getTable(SAMPLE);
    samples.insert(sample("1", "kind", BLOOD, "volume", 1));
    Row change = sample("insert".equals(write) ? "2" : "1", "mg_tableclass", BLOOD, "volume", 5);

    Executable writeAsModule =
        switch (write) {
          case "insert" -> () -> samples.insert(change);
          case "update" -> () -> samples.update(change);
          default -> () -> samples.save(change);
        };

    MolgenisException error = assertThrows(MolgenisException.class, writeAsModule);

    assertTrue(error.getMessage().contains("is a module"), error.getMessage());
    assertEquals(List.of("1"), idsIn(schema, SAMPLE));
    assertEquals(1, only(schema, BLOOD, "1").getInteger("volume"));
  }

  @Test
  void savingAReadonlyModuleColumnKeepsTheStoredSelection() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    schema
        .getTable(SAMPLE)
        .getMetadata()
        .alterColumn(column("kind", MODULE_ARRAY).setReadonly(true));
    Table samples = schema.getTable(SAMPLE);
    samples.insert(sample("1", "kind", BLOOD, "volume", 1));

    samples.save(sample("1", "kind", TISSUE, "volume", 5, "organ", "skin"));

    assertEquals(BLOOD, only(schema, SAMPLE, "1").getString("kind"));
    assertEquals(5, only(schema, BLOOD, "1").getInteger("volume"));
    assertTrue(idsIn(schema, TISSUE).isEmpty());
  }

  @Test
  void theLastOfTwoUpdatesOfOneRowDecidesItsModules() {
    Schema schema = sampleSchema(MODULE_ARRAY);
    Table samples = schema.getTable(SAMPLE);
    samples.insert(sample("switched"), sample("restored", "kind", BLOOD, "volume", 1));

    samples.update(
        sample("switched", "kind", BLOOD, "volume", 1, "organ", null),
        sample("switched", "kind", TISSUE, "volume", null, "organ", "skin"),
        sample("restored", "kind", null, "volume", null, "organ", null),
        sample("restored", "kind", BLOOD, "volume", 5, "organ", null));

    assertEquals(TISSUE, only(schema, SAMPLE, "switched").getString("kind"));
    assertEquals("skin", only(schema, TISSUE, "switched").getString("organ"));
    assertEquals(List.of("switched"), idsIn(schema, TISSUE));
    assertEquals(BLOOD, only(schema, SAMPLE, "restored").getString("kind"));
    assertEquals(5, only(schema, BLOOD, "restored").getInteger("volume"));
    assertEquals(List.of("restored"), idsIn(schema, BLOOD));
  }

  @ParameterizedTest
  @ValueSource(strings = {"update", "save"})
  void aModuleRowThatNoSelectionNamesIsReplacedWhenTheModuleIsSelected(String write) {
    Schema schema = sampleSchema(MODULE_ARRAY);
    Table samples = schema.getTable(SAMPLE);
    samples.insert(sample("1"));
    SqlTable blood = (SqlTable) schema.getTable(BLOOD);
    blood.insertLocalBatch(
        List.of(sample("1", "volume", 1, "unit", "l")),
        false,
        SqlTable.getLocalStoredColumns(blood, blood.getMetadata().getColumnsWithoutHeadings()));
    Row change = sample("1", "kind", BLOOD, "volume", 7);

    if ("save".equals(write)) {
      samples.save(change);
    } else {
      samples.update(change);
    }

    assertEquals(7, only(schema, BLOOD, "1").getInteger("volume"));
    assertEquals("ml", only(schema, BLOOD, "1").getString("unit"));
  }
}
