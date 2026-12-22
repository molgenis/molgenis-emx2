package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;

class SqlRefArrayFilterTest {

  private static final String SCHEMA_NAME = SqlRefArrayFilterTest.class.getSimpleName();
  private static final String RESOURCE = "resource";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String CITY = "city";
  private static final String PREVIOUS = "previousOrganisations";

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
    schema.getTable("Resources").insert(row(ID, "r1"), row(ID, "r2"));
    schema
        .getTable("Organisations")
        .insert(
            row(RESOURCE, "r1", ID, "umcg", CITY, "Groningen"),
            row(RESOURCE, "r1", ID, "rug", CITY, "Groningen"),
            row(RESOURCE, "r2", ID, "rug", CITY, "Utrecht"),
            row(RESOURCE, "r2", ID, "other", CITY, "Utrecht"));
    schema
        .getTable("Contacts")
        .insert(
            row(RESOURCE, "r1", NAME, "Joop", PREVIOUS, "rug"),
            row(RESOURCE, "r2", NAME, "Ann", PREVIOUS, "other"),
            row(RESOURCE, "r2", NAME, "Dan", PREVIOUS, "rug"));
  }

  @Test
  void refArrayFilterWithASharedKeyPart_matchesOnlyTheOrganisationsOfTheContactsOwnResource() {
    assertEquals(
        "{\"Contacts\": [{\"name\": \"Joop\"}]}",
        schema
            .getTable("Contacts")
            .query()
            .select(s(NAME))
            .where(f(PREVIOUS, f(CITY, EQUALS, "Groningen")))
            .retrieveJSON());
  }

  @Test
  void refArrayFilterByNameAlone_matchesTheContactsOfEveryResource() {
    assertEquals(
        "{\"Contacts\": [{\"name\": \"Dan\"}, {\"name\": \"Joop\"}]}",
        schema
            .getTable("Contacts")
            .query()
            .select(s(NAME))
            .where(f(PREVIOUS, f(ID, EQUALS, "rug")))
            .orderBy(NAME)
            .retrieveJSON());
  }
}
