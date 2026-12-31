package org.molgenis.emx2.rdf.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.util.Values;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;

/** The reader may view variants and findings, and may only count people. */
class HiddenLinkTest extends RdfServiceTestRunner {
  private static final String SCHEMA_NAME = HiddenLinkTest.class.getSimpleName();
  private static final Username READER = new Username(SCHEMA_NAME + "_reader");

  @BeforeAll
  static void beforeAll() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table("People", column("id").setPkey()),
        table(
            "Variants",
            column("id").setPkey(),
            column("carriers").setType(REF_ARRAY).setRefTable("People")),
        table("Findings", column("person").setType(REF).setRefTable("People").setPkey()));
    schema.getTable("People").insert(row("id", "ann"));
    schema.getTable("Variants").insert(row("id", "v1", "carriers", "ann"));
    schema.getTable("Findings").insert(row("person", "ann"));
    schema.createRole("Reader");
    schema.grant("Reader", new TablePermission("Variants").select(true));
    schema.grant("Reader", new TablePermission("Findings").select(true));
    if (!database.hasUser(READER)) {
      database.addUser(READER);
    }
    schema.addMember(READER, "Reader");
    schema.addMember(READER, Privileges.COUNT.toString());
  }

  @Test
  void withoutViewerOnTheLinkedTable_rowsHaveNoLink() throws IOException {
    IRI variant = Values.iri(getApi(SCHEMA_NAME) + "Variants/id=v1");
    IRI carriers = Values.iri(getApi(SCHEMA_NAME) + "Variants/column/carriers");
    IRI ann = Values.iri(getApi(SCHEMA_NAME) + "People/id=ann");

    assertEquals(Set.of(ann), resourcesAsAdmin("Variants").get(variant).get(carriers));
    Map<Resource, Map<IRI, Set<Value>>> asReader = resourcesAsReader("Variants");
    assertTrue(asReader.containsKey(variant));
    assertFalse(asReader.get(variant).containsKey(carriers));
  }

  @Test
  void aTableWithAHiddenLinkInItsKey_hasNoRows() throws IOException {
    IRI finding = Values.iri(getApi(SCHEMA_NAME) + "Findings/person=ann");

    assertTrue(resourcesAsAdmin("Findings").containsKey(finding));
    assertFalse(resourcesAsReader("Findings").toString().contains("ann"));
  }

  private static Map<Resource, Map<IRI, Set<Value>>> resourcesAsAdmin(String table)
      throws IOException {
    return parseTableRdf(database.getSchema(SCHEMA_NAME), table).getResources();
  }

  private static Map<Resource, Map<IRI, Set<Value>>> resourcesAsReader(String table)
      throws IOException {
    try {
      database.setActiveUser(READER);
      return parseTableRdf(database.getSchema(SCHEMA_NAME), table).getResources();
    } finally {
      database.becomeAdmin();
    }
  }
}
