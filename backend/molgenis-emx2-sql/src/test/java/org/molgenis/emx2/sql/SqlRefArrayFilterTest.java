package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.FilterBean.and;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import org.jooq.Select;
import org.jooq.conf.ParamType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;

class SqlRefArrayFilterTest {

  private static final String SCHEMA_NAME = SqlRefArrayFilterTest.class.getSimpleName();
  private static final String RESOURCE = "resource";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String CITY = "city";
  private static final String PREVIOUS = "previousOrganisations";
  private static final String VISITED = "visited";

  private static Schema schema;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.dropSchemaIfExists(SCHEMA_NAME);
    schema = database.createSchema(SCHEMA_NAME);
    schema.create(
        table("Resources", column(ID).setPkey()),
        table(
            "Organisations",
            column(RESOURCE).setType(ColumnType.REF).setRefTable("Resources").setPkey(),
            column(ID).setPkey(),
            column(CITY)));
    schema.create(
        table(
            "Contacts",
            column(RESOURCE).setType(ColumnType.REF).setRefTable("Resources").setPkey(),
            column(NAME).setPkey(),
            column(PREVIOUS)
                .setType(ColumnType.REF_ARRAY)
                .setRefTable("Organisations")
                .setRefLink(RESOURCE)));
    schema.create(table("Managers", column("budget")).setInheritName("Contacts"));
    schema.create(
        table(
            "NotesWithoutKey",
            column(ID).setPkey(),
            column(PREVIOUS)
                .setType(ColumnType.REF_ARRAY)
                .setRefTable("Organisations")
                .setRefLink(RESOURCE),
            column(VISITED).setType(ColumnType.REF_ARRAY).setRefTable("Organisations"),
            column(RESOURCE).setType(ColumnType.REF).setRefTable("Resources")));
    schema.getTable("Resources").insert(row(ID, "r1"), row(ID, "r2"));
    schema
        .getTable("Organisations")
        .insert(
            row(RESOURCE, "r1", ID, "umcg", CITY, "Groningen"),
            row(RESOURCE, "r1", ID, "rug", CITY, "Groningen"),
            row(RESOURCE, "r2", ID, "rug", CITY, "Utrecht"),
            row(RESOURCE, "r2", ID, "other", CITY, "Utrecht"),
            row(RESOURCE, "r2", ID, "o1", CITY, "Zwolle"));
    List<Row> manyOrganisations = new ArrayList<>();
    for (int i = 1; i <= SqlQuery.MAX_KEYS_FOR_OVERLAP + 20; i++) {
      manyOrganisations.add(row(RESOURCE, "r1", ID, "o" + i, CITY, "Assen"));
    }
    schema.getTable("Organisations").insert(manyOrganisations);
    schema
        .getTable("Contacts")
        .insert(
            row(RESOURCE, "r1", NAME, "Joop", PREVIOUS, "rug"),
            row(RESOURCE, "r2", NAME, "Ann", PREVIOUS, "other"),
            row(RESOURCE, "r2", NAME, "Dan", PREVIOUS, "rug"),
            row(RESOURCE, "r2", NAME, "Eva", PREVIOUS, "o1"),
            row(RESOURCE, "r2", NAME, "Fay"));
    schema
        .getTable("Managers")
        .insert(row(RESOURCE, "r1", NAME, "Kim", PREVIOUS, "o1,rug", "budget", "7"));
    Table notes = schema.getTable("NotesWithoutKey");
    notes.insert(
        row(ID, "n1", RESOURCE, "r1", PREVIOUS, "o1")
            .set("visited.resource", "r1,r2")
            .set("visited.id", "o1,rug"),
        row(ID, "n2", RESOURCE, "r2", PREVIOUS, "o1")
            .set("visited.resource", "r2")
            .set("visited.id", "o1"));
    notes.getMetadata().alterColumn(column(ID).setKey(0));
  }

  @Test
  void refArrayFilterWithASharedKeyPart_matchesOnlyTheOrganisationsOfTheContactsOwnResource() {
    assertEquals(
        "{\"Contacts\": [{\"name\": \"Joop\"}, {\"name\": \"Kim\"}]}",
        schema
            .getTable("Contacts")
            .query()
            .select(s(NAME))
            .where(f(PREVIOUS, f(CITY, EQUALS, "Groningen")))
            .orderBy(NAME)
            .retrieveJSON());
  }

  @Test
  void refArrayFilterByNameAlone_matchesTheContactsOfEveryResource() {
    assertEquals(
        "{\"Contacts\": [{\"name\": \"Dan\"}, {\"name\": \"Joop\"}, {\"name\": \"Kim\"}]}",
        schema
            .getTable("Contacts")
            .query()
            .select(s(NAME))
            .where(f(PREVIOUS, f(ID, EQUALS, "rug")))
            .orderBy(NAME)
            .retrieveJSON());
  }

  @ParameterizedTest
  @CsvSource({"Assen,1", "Groningen,2", "Zwolle,1", "Paris,0"})
  void refArrayFilterWithASharedKeyPart_countsTheSameForManyFewAndNoKeys(String city, int count) {
    Filter filter = f(PREVIOUS, f(CITY, EQUALS, city));
    assertEquals(
        "{\"Contacts_agg\": {\"count\": " + count + "}}",
        schema.agg("Contacts").select(s("count")).where(filter).retrieveJSON());
    assertEquals(
        "{\"Contacts_groupBy\":[{\"_count\":" + count + "}]}",
        schema.groupBy("Contacts").select(s("_count")).where(filter).retrieveJSON());
  }

  @ParameterizedTest
  @CsvSource({"Assen,2", "Groningen,3", "Zwolle,2", "Paris,1"})
  void refArrayFilterWithASharedKeyPart_worksInsideOr(String city, int count) {
    Filter filter = or(f(PREVIOUS, f(CITY, EQUALS, city)), f(NAME, EQUALS, "Fay"));
    assertEquals(
        "{\"Contacts_agg\": {\"count\": " + count + "}}",
        schema.agg("Contacts").select(s("count")).where(filter).retrieveJSON());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Assen", "Groningen"})
  void refArrayFilterWithASharedKeyPart_worksOnAnInheritedColumn(String city) {
    assertEquals(
        "{\"Managers\": [{\"budget\": \"7\"}]}",
        schema
            .getTable("Managers")
            .query()
            .select(s("budget"))
            .where(f(PREVIOUS, f(CITY, EQUALS, city)))
            .retrieveJSON());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Assen", "Groningen"})
  void refArrayFilterWithASharedKeyPart_runsNoSubqueryPerRow(String city) {
    SqlTableMetadata contacts = (SqlTableMetadata) schema.getTable("Contacts").getMetadata();
    Select<?> rows =
        new SqlQuery((SqlSchemaMetadata) schema.getMetadata(), "Contacts")
            .filteredRows(contacts, "c", and(f(PREVIOUS, f(CITY, EQUALS, city))), new String[0]);
    String plan =
        ((SqlDatabase) schema.getDatabase())
            .getJooq()
            .fetchSingle("explain (format json) " + rows.getSQL(ParamType.INLINED))
            .get(0, String.class);
    assertFalse(plan.contains("SubPlan"), plan);
  }

  @ParameterizedTest
  @ValueSource(strings = {PREVIOUS, VISITED})
  void refArrayFilter_worksOnATableWithoutPrimaryKey(String column) {
    assertEquals(
        "{\"NotesWithoutKey_agg\": {\"count\": 1}}",
        schema
            .agg("NotesWithoutKey")
            .select(s("count"))
            .where(f(column, f(CITY, EQUALS, "Assen")))
            .retrieveJSON());
  }
}
