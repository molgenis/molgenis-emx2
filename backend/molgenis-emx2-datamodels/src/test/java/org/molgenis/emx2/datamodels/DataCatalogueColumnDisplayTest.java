package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnDisplay;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.datamodels.profiles.SchemaFromProfile;

class DataCatalogueColumnDisplayTest {

  private static final List<String> RESOURCE_SUBCLASSES =
      List.of("Networks", "Catalogues", "Collections");
  private static final List<String> NONE = List.of();

  private record Declared(
      String table, String column, ColumnDisplay display, List<String> inheritedBy) {}

  private static final List<Declared> DECLARED =
      List.of(
          new Declared("Resources", "name", ColumnDisplay.TITLE, RESOURCE_SUBCLASSES),
          new Declared("Resources", "description", ColumnDisplay.DESCRIPTION, RESOURCE_SUBCLASSES),
          new Declared("Resources", "logo", ColumnDisplay.LOGO, RESOURCE_SUBCLASSES),
          new Declared("Resources", "tables", ColumnDisplay.TABLE, RESOURCE_SUBCLASSES),
          new Declared(
              "Resources", "organisations involved", ColumnDisplay.CARDS, RESOURCE_SUBCLASSES),
          new Declared("Resources", "people involved", ColumnDisplay.CARDS, RESOURCE_SUBCLASSES),
          new Declared("Resources", "publications", ColumnDisplay.BULLETS, RESOURCE_SUBCLASSES),
          new Declared("Resources", "documentation", ColumnDisplay.LINKS, RESOURCE_SUBCLASSES),
          new Declared("Resources", "publisher", ColumnDisplay.HIDDEN, RESOURCE_SUBCLASSES),
          new Declared("Resources", "creator", ColumnDisplay.HIDDEN, RESOURCE_SUBCLASSES),
          new Declared("Resources", "contact point", ColumnDisplay.HIDDEN, RESOURCE_SUBCLASSES),
          new Declared("Collections", "keywords", ColumnDisplay.HIDDEN, NONE),
          new Declared("Collections", "subpopulations", ColumnDisplay.TABLE, NONE),
          new Declared("Collections", "collection events", ColumnDisplay.TABLE, NONE),
          new Declared("Collections", "part of networks", ColumnDisplay.CARDS, NONE),
          new Declared("Collection events", "name", ColumnDisplay.TITLE, NONE),
          new Declared("Collection events", "description", ColumnDisplay.DETAIL, NONE),
          new Declared("Collection events", "number of participants", ColumnDisplay.DETAIL, NONE),
          new Declared("Collection events", "subpopulations", ColumnDisplay.TABLE, NONE),
          new Declared("Collection events", "creator", ColumnDisplay.CARDS, NONE),
          new Declared("Subpopulations", "name", ColumnDisplay.TITLE, NONE),
          new Declared("Subpopulations", "description", ColumnDisplay.DETAIL, NONE),
          new Declared("Subpopulations", "number of participants", ColumnDisplay.DETAIL, NONE),
          new Declared("Tables", "name", ColumnDisplay.TITLE, NONE),
          new Declared("Tables", "description", ColumnDisplay.DETAIL, NONE),
          new Declared("Tables", "number of rows", ColumnDisplay.DETAIL, NONE),
          new Declared(
              "Agents", "organisation name", ColumnDisplay.TITLE, List.of("Organisations")),
          new Declared("Agents", "logo", ColumnDisplay.LOGO, List.of("Organisations")),
          new Declared(
              "Agents", "organisation website", ColumnDisplay.DETAIL, List.of("Organisations")),
          new Declared("Contacts", "display name", ColumnDisplay.TITLE, NONE),
          new Declared("Contacts", "role description", ColumnDisplay.DESCRIPTION, NONE),
          new Declared("Contacts", "photo", ColumnDisplay.LOGO, NONE),
          new Declared("Contacts", "role", ColumnDisplay.DETAIL, NONE),
          new Declared("Contacts", "email", ColumnDisplay.DETAIL, NONE),
          new Declared("Publications", "title", ColumnDisplay.TITLE, NONE),
          new Declared("Documentation", "name", ColumnDisplay.TITLE, NONE));

  @Test
  void dataCatalogueModelDeclaresDisplaysAndHeadings() {
    SchemaMetadata schema = new SchemaFromProfile("_profiles/DataCatalogue.yaml").create();

    for (Declared d : DECLARED) {
      assertDeclared(schema, d.table(), d, "declared on");
      for (String subclass : d.inheritedBy()) {
        assertDeclared(schema, subclass, d, "inherited by");
      }
    }

    long columnsWithDisplay =
        schema.getTables().stream()
            .flatMap(t -> t.getNonInheritedColumns().stream())
            .filter(c -> c.getDisplay() != null)
            .count();
    assertEquals(DECLARED.size(), columnsWithDisplay, "columns with a display");

    List<Column> events = schema.getTableMetadata("Collection events").getColumns();
    assertEquals(
        List.of("details", "subpopulations section", "contents"),
        events.stream()
            .filter(c -> c.getColumnType() == ColumnType.HEADING)
            .map(Column::getName)
            .toList());
    assertEquals(
        List.of("Details", "Subpopulations", "Contents"),
        events.stream()
            .filter(c -> c.getColumnType() == ColumnType.HEADING)
            .map(Column::getLabel)
            .toList());
    assertEquals(
        List.of(List.of("subpopulations")),
        columnsBetweenHeadings(events).stream()
            .filter(block -> block.contains("subpopulations"))
            .toList());
  }

  private static void assertDeclared(SchemaMetadata schema, String table, Declared d, String how) {
    TableMetadata tableMetadata = schema.getTableMetadata(table);
    Column column = tableMetadata.getColumn(d.column());
    String where = d.column() + " " + how + " " + table;
    assertEquals(d.display(), column.getDisplay(), "display of " + where);
  }

  private static List<List<String>> columnsBetweenHeadings(List<Column> columns) {
    List<List<String>> blocks = new ArrayList<>();
    List<String> current = null;
    for (Column c : columns) {
      if (c.getColumnType() == ColumnType.HEADING) {
        if (current != null) {
          blocks.add(current);
        }
        current = new ArrayList<>();
      } else if (current != null) {
        current.add(c.getName());
      }
    }
    return blocks;
  }
}
