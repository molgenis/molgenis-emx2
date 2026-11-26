package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnDisplay;
import org.molgenis.emx2.ColumnRole;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.datamodels.profiles.SchemaFromProfile;

class DataCatalogueRoleDisplayTest {

  private static final List<String> RESOURCE_SUBCLASSES =
      List.of("Networks", "Catalogues", "Collections");
  private static final List<String> NONE = List.of();

  private record Declared(
      String table,
      String column,
      ColumnRole role,
      ColumnDisplay display,
      List<String> inheritedBy) {}

  private static final List<Declared> DECLARED =
      List.of(
          new Declared("Resources", "name", ColumnRole.TITLE, null, RESOURCE_SUBCLASSES),
          new Declared(
              "Resources", "description", ColumnRole.DESCRIPTION, null, RESOURCE_SUBCLASSES),
          new Declared("Resources", "logo", ColumnRole.LOGO, null, RESOURCE_SUBCLASSES),
          new Declared("Resources", "tables", null, ColumnDisplay.TABLE, RESOURCE_SUBCLASSES),
          new Declared(
              "Resources",
              "organisations involved",
              null,
              ColumnDisplay.CARDS,
              RESOURCE_SUBCLASSES),
          new Declared(
              "Resources", "people involved", null, ColumnDisplay.CARDS, RESOURCE_SUBCLASSES),
          new Declared(
              "Resources", "publications", null, ColumnDisplay.BULLETS, RESOURCE_SUBCLASSES),
          new Declared(
              "Resources", "documentation", null, ColumnDisplay.LINKS, RESOURCE_SUBCLASSES),
          new Declared("Collections", "subpopulations", null, ColumnDisplay.TABLE, NONE),
          new Declared("Collections", "collection events", null, ColumnDisplay.TABLE, NONE),
          new Declared("Collections", "part of networks", null, ColumnDisplay.CARDS, NONE),
          new Declared("Collection events", "name", ColumnRole.TITLE, null, NONE),
          new Declared("Collection events", "description", ColumnRole.DETAIL, null, NONE),
          new Declared(
              "Collection events", "number of participants", ColumnRole.DETAIL, null, NONE),
          new Declared("Collection events", "subpopulations", null, ColumnDisplay.TABLE, NONE),
          new Declared("Collection events", "creator", null, ColumnDisplay.CARDS, NONE),
          new Declared("Subpopulations", "name", ColumnRole.TITLE, null, NONE),
          new Declared("Subpopulations", "description", ColumnRole.DETAIL, null, NONE),
          new Declared("Subpopulations", "number of participants", ColumnRole.DETAIL, null, NONE),
          new Declared("Tables", "name", ColumnRole.TITLE, null, NONE),
          new Declared("Tables", "description", ColumnRole.DETAIL, null, NONE),
          new Declared("Tables", "number of rows", ColumnRole.DETAIL, null, NONE),
          new Declared(
              "Agents", "organisation name", ColumnRole.TITLE, null, List.of("Organisations")),
          new Declared("Agents", "logo", ColumnRole.LOGO, null, List.of("Organisations")),
          new Declared(
              "Agents", "organisation website", ColumnRole.DETAIL, null, List.of("Organisations")),
          new Declared("Contacts", "display name", ColumnRole.TITLE, null, NONE),
          new Declared("Contacts", "role description", ColumnRole.DESCRIPTION, null, NONE),
          new Declared("Contacts", "photo", ColumnRole.LOGO, null, NONE),
          new Declared("Contacts", "role", ColumnRole.DETAIL, null, NONE),
          new Declared("Contacts", "email", ColumnRole.DETAIL, null, NONE),
          new Declared("Publications", "title", ColumnRole.TITLE, null, NONE),
          new Declared("Documentation", "name", ColumnRole.TITLE, null, NONE));

  @Test
  void dataCatalogueModelDeclaresRolesDisplaysAndHeadings() {
    SchemaMetadata schema = new SchemaFromProfile("_profiles/DataCatalogue.yaml").create();

    for (Declared d : DECLARED) {
      assertDeclared(schema, d.table(), d, "declared on");
      for (String subclass : d.inheritedBy()) {
        assertDeclared(schema, subclass, d, "inherited by");
      }
    }

    long columnsWithRoleOrDisplay =
        schema.getTables().stream()
            .flatMap(t -> t.getNonInheritedColumns().stream())
            .filter(c -> c.getRole() != null || c.getDisplay() != null)
            .count();
    assertEquals(DECLARED.size(), columnsWithRoleOrDisplay, "columns with a role or display");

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
    assertEquals(d.role(), column.getRole(), "role of " + where);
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
