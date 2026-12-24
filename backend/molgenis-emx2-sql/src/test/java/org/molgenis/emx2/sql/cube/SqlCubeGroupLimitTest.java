package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlCubeGroupLimitTest {

  private static final String SCHEMA_NAME = SqlCubeGroupLimitTest.class.getSimpleName();
  private static final String TERMS = "Terms";
  private static final String FINDINGS = "findings";
  private static final String TREATMENTS = "treatments";
  private static final String COUNT = "\"_count\"";

  private static Schema schema;

  /** P1 is in 500 x 500 groups, and P2 is in one more. */
  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(TERMS).setTableType(TableType.ONTOLOGIES),
        table(
            "Patients",
            column("id").setPkey(),
            column(FINDINGS).setType(ONTOLOGY_ARRAY).setRefTable(TERMS),
            column(TREATMENTS).setType(ONTOLOGY_ARRAY).setRefTable(TERMS)));
    List<String> terms = IntStream.range(0, 500).mapToObj(i -> "t" + i).toList();
    schema.getTable(TERMS).insert(terms.stream().map(term -> row("name", term)).toList());
    Row patient = row("id", "P1");
    patient.setStringArray(FINDINGS, terms.toArray(String[]::new));
    patient.setStringArray(TREATMENTS, terms.toArray(String[]::new));
    schema.getTable("Patients").insert(patient, row("id", "P2"));
  }

  @Test
  void aCubeWithMoreThanTheMaximumOfGroups_isRefused() {
    Query query = cube();
    String message = assertThrows(MolgenisException.class, query::retrieveJSON).getMessage();
    assertTrue(message.contains("more than 250000 groups"), message);
  }

  @Test
  void aCubeWithTheMaximumOfGroups_isAnswered() {
    String json = cube().where(f("id", EQUALS, "P1")).retrieveJSON();
    assertEquals(250_000, groupsIn(json));
  }

  @Test
  void aSubtotal_countsForTheMaximumToo() {
    Query query = cube().select(s("_totalOver")).where(f("id", EQUALS, "P1"));
    String message = assertThrows(MolgenisException.class, query::retrieveJSON).getMessage();
    assertTrue(message.contains("more than 250000 groups"), message);
  }

  @Test
  void aLimit_givesTheFirstGroupsOfACubeWithTooManyGroups() {
    assertEquals(20, groupsIn(cube().limit(20).retrieveJSON()));
    Query aboveTheMaximum = cube().limit(300_000);
    assertThrows(MolgenisException.class, aboveTheMaximum::retrieveJSON);
  }

  private static int groupsIn(String json) {
    return json.split(COUNT, -1).length - 1;
  }

  private static Query cube() {
    return schema
        .cube("Patients")
        .select(s("_count"), s(FINDINGS, s("name")), s(TREATMENTS, s("name")));
  }
}
