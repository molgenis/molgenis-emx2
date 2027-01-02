package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import org.jooq.conf.ParamType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlGroupByLinkedTablesTest {

  private static final String INHERIT =
      SqlGroupByLinkedTablesTest.class.getSimpleName() + "_inherit";
  private static final String BELOW = SqlGroupByLinkedTablesTest.class.getSimpleName() + "_below";
  private static final String COUNT = "_count";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String PATIENTS = "Patients";
  private static final String SAMPLES = "samples";
  private static final String SAMPLES_TABLE = "Samples";
  private static final String TYPE = "type";
  private static final String ALIVE = "alive";
  private static final String PATIENT = "patient";
  private static final String TUMOUR = "tumour";

  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    createInherit();
    createBelow();
  }

  private static void createInherit() {
    database.dropSchemaIfExists(INHERIT);
    Schema schema = database.createSchema(INHERIT);
    schema.create(
        table("Persons", column(ID).setPkey()),
        table(PATIENTS).setInheritName("Persons"),
        table(
            SAMPLES_TABLE,
            column(ID).setPkey(),
            column("person").setType(REF).setRefTable("Persons"),
            column(TUMOUR).setType(BOOL)));
    schema
        .getTable("Persons")
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable(SAMPLES_TABLE).setRefBack("person"));
    schema.getTable("Persons").insert(row(ID, "A"));
    schema.getTable(PATIENTS).insert(row(ID, "B"), row(ID, "C"));
    schema
        .getTable(SAMPLES_TABLE)
        .insert(
            row(ID, "s1", "person", "A", TUMOUR, true),
            row(ID, "s2", "person", "B", TUMOUR, true),
            row(ID, "s3", "person", "B", TUMOUR, false));
  }

  private static void createBelow() {
    database.dropSchemaIfExists(BELOW);
    Schema schema = database.createSchema(BELOW);
    schema.create(
        table("Types", column(NAME).setPkey(), column("malignant").setType(BOOL)),
        table(PATIENTS, column(ID).setPkey(), column(ALIVE).setType(BOOL)),
        table(
            SAMPLES_TABLE,
            column(ID).setPkey(),
            column(PATIENT).setType(REF).setRefTable(PATIENTS),
            column(TYPE).setType(REF).setRefTable("Types"),
            column("weight").setType(INT)));
    schema.create(
        table(
            "Aliquots",
            column(ID).setPkey(),
            column("sample").setType(REF).setRefTable(SAMPLES_TABLE),
            column("frozen").setType(BOOL)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable(SAMPLES_TABLE).setRefBack(PATIENT));
    schema
        .getTable(SAMPLES_TABLE)
        .getMetadata()
        .add(column("aliquots").setType(REFBACK).setRefTable("Aliquots").setRefBack("sample"));
    schema
        .getTable("Types")
        .insert(row(NAME, TUMOUR, "malignant", true), row(NAME, "normal", "malignant", false));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", ALIVE, true), row(ID, "P2", ALIVE, false), row(ID, "P3", ALIVE, true));
    schema
        .getTable(SAMPLES_TABLE)
        .insert(
            row(ID, "s1", PATIENT, "P1", TYPE, TUMOUR, "weight", 5),
            row(ID, "s2", PATIENT, "P1", TYPE, "normal", "weight", 5),
            row(ID, "s3", PATIENT, "P2", TYPE, TUMOUR, "weight", 7));
    schema
        .getTable("Aliquots")
        .insert(
            row(ID, "a1", "sample", "s1", "frozen", true),
            row(ID, "a2", "sample", "s1", "frozen", false),
            row(ID, "a3", "sample", "s3", "frozen", true));
  }

  private static List<String> groups(
      String schemaName,
      String baseTable,
      Function<JsonNode, String> describe,
      SelectColumn... columns)
      throws IOException {
    String json = database.getSchema(schemaName).groupBy(baseTable).select(columns).retrieveJSON();
    List<String> found = new ArrayList<>();
    for (JsonNode group : new ObjectMapper().readTree(json).get(baseTable + "_groupBy")) {
      found.add(describe.apply(group));
    }
    Collections.sort(found);
    return found;
  }

  private static String text(JsonNode node, String... path) {
    JsonNode current = node;
    for (String step : path) {
      if (current == null || current.isNull()) {
        return "none";
      }
      current = current.get(step);
    }
    return current == null || current.isNull() ? "none" : current.asText();
  }

  @Test
  void aListRowOfARowOutsideTheBaseTable_isNotCounted() throws IOException {
    assertEquals(
        List.of(
            "false patients=1 samples=1",
            "none patients=1 samples=none",
            "true patients=1 samples=1"),
        groups(
            INHERIT,
            PATIENTS,
            group ->
                text(group, SAMPLES, TUMOUR)
                    + " patients="
                    + text(group, COUNT)
                    + " samples="
                    + text(group, SAMPLES, COUNT),
            s(COUNT),
            s(SAMPLES, s(COUNT), s(TUMOUR))));
  }

  @Test
  void typeBelowAList_withADimensionOfTheBaseTable_groupsByTheLinkedRow() throws IOException {
    assertEquals(
        List.of(
            "alive=false malignant=true patients=1 samples=1",
            "alive=true malignant=false patients=1 samples=1",
            "alive=true malignant=none patients=1 samples=none",
            "alive=true malignant=true patients=1 samples=1"),
        groups(
            BELOW,
            PATIENTS,
            group ->
                "alive="
                    + text(group, ALIVE)
                    + " malignant="
                    + text(group, SAMPLES, TYPE, "malignant")
                    + " patients="
                    + text(group, COUNT)
                    + " samples="
                    + text(group, SAMPLES, COUNT),
            s(COUNT),
            s(ALIVE),
            s(SAMPLES, s(COUNT), s(TYPE, s("malignant")))));
  }

  @Test
  void listBelowAList_withADimensionOfTheBaseTable_countsEachLinkedRowOncePerGroup()
      throws IOException {
    assertEquals(
        List.of(
            "alive=false frozen=true patients=1 samples=1 aliquots=1",
            "alive=true frozen=false patients=1 samples=1 aliquots=1",
            "alive=true frozen=none patients=1 samples=1 aliquots=none",
            "alive=true frozen=none patients=1 samples=none aliquots=none",
            "alive=true frozen=true patients=1 samples=1 aliquots=1"),
        groups(
            BELOW,
            PATIENTS,
            group ->
                "alive="
                    + text(group, ALIVE)
                    + " frozen="
                    + text(group, SAMPLES, "aliquots", "frozen")
                    + " patients="
                    + text(group, COUNT)
                    + " samples="
                    + text(group, SAMPLES, COUNT)
                    + " aliquots="
                    + text(group, SAMPLES, "aliquots", COUNT),
            s(COUNT),
            s(ALIVE),
            s(SAMPLES, s(COUNT), s("aliquots", s(COUNT), s("frozen")))));
  }

  @Test
  void aLinkedTableFilterBelowAList_withADimensionOfTheBaseTable_limitsTheLinkedRows()
      throws IOException {
    assertEquals(
        List.of(
            "alive=false type=tumour patients=1",
            "alive=true type=none patients=1",
            "alive=true type=none patients=1",
            "alive=true type=tumour patients=1"),
        groups(
            BELOW,
            PATIENTS,
            group ->
                "alive="
                    + text(group, ALIVE)
                    + " type="
                    + text(group, SAMPLES, TYPE, NAME)
                    + " patients="
                    + text(group, COUNT),
            s(COUNT),
            s(ALIVE),
            s(SAMPLES, s(TYPE, s(NAME)).where(f(NAME, EQUALS, TUMOUR)))));
  }

  @Test
  void listBehindARef_countsARowOnceWhenBaseRowsShareIt() throws IOException {
    assertEquals(
        List.of("base=3 samples=3 weight=17"),
        groups(
            BELOW,
            SAMPLES_TABLE,
            group ->
                "base="
                    + text(group, COUNT)
                    + " samples="
                    + text(group, PATIENT, SAMPLES, COUNT)
                    + " weight="
                    + text(group, PATIENT, SAMPLES, "_sum", "weight"),
            s(COUNT),
            s(PATIENT, s(SAMPLES, s(COUNT), s("_sum", s("weight"))))));
  }

  @Test
  void aFilterOnTheBaseTable_runsOnce() {
    GroupBy groupBy =
        new GroupBy((SqlTableMetadata) database.getSchema(BELOW).getTable(PATIENTS).getMetadata());
    groupBy.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))).where(f(ID, EQUALS, "P1"));
    String sql = groupBy.toJooqSelect().getSQL(ParamType.INLINED);
    assertEquals(2, sql.split("'P1'", -1).length, sql);
  }

  @Test
  void emptyFilterOnARefback_selectsTheRowsWithAnyListRow() {
    assertEquals(
        "{\"Patients\": [{\"id\": \"P1\"}, {\"id\": \"P2\"}]}",
        database
            .getSchema(BELOW)
            .getTable(PATIENTS)
            .query()
            .select(s(ID))
            .where(f(SAMPLES))
            .orderBy(ID)
            .retrieveJSON());
  }
}
