package org.molgenis.emx2.sql.cube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.DATE_ARRAY;
import static org.molgenis.emx2.ColumnType.DECIMAL;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class SqlCubeBinsAndLevelsTest {

  private static final String SCHEMA_NAME = SqlCubeBinsAndLevelsTest.class.getSimpleName();
  private static final String PATIENTS = "Patients";
  private static final String DISEASES = "Diseases";
  private static final String DISEASE = "disease";
  private static final String COUNT = "_count";
  private static final String NAME = "name";

  private static Schema schema;

  @BeforeAll
  static void setup() {
    Database database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(DISEASES).setTableType(TableType.ONTOLOGIES),
        table(
            PATIENTS,
            column("id").setPkey(),
            column("visits").setType(DATE_ARRAY),
            column(DISEASE).setType(ONTOLOGY).setRefTable(DISEASES)));
    schema.getTable(DISEASES).insert(row(NAME, "cardio"), row(NAME, "heart", "parent", "cardio"));
    schema
        .getTable(PATIENTS)
        .insert(
            row("id", "P1", "visits", "2019-01-01,2019-06-01,2020-02-01", DISEASE, "heart"),
            row("id", "P2", "visits", "2019-03-01"),
            row("id", "P3"));
  }

  @Test
  void anArrayOfDatesWithoutCubeBins_countsABaseRowOncePerYear() {
    assertEquals(
        "{\"Patients_cube\":["
            + "{\"_count\":2,\"visits\":{\"from\":\"2019-01-01\",\"to\":\"2020-01-01\"}},"
            + "{\"_count\":1,\"visits\":{\"from\":\"2020-01-01\",\"to\":\"2021-01-01\"}},"
            + "{\"_count\":1,\"visits\":null}]}",
        schema.cube(PATIENTS).select(s(COUNT), s("visits")).retrieveJSON());
  }

  @Test
  void aLinkBelowALevel_isRefused() {
    Query cube =
        schema.cube(PATIENTS).select(s(COUNT), s(DISEASE, s(NAME), s("parent", s(NAME))).level(1));
    MolgenisException exception = assertThrows(MolgenisException.class, cube::retrieveJSON);
    assertTrue(exception.getMessage().contains("only labels and aggregates"));
  }

  @Test
  void aNewColumnType_keepsTheCubeBinsThatFitIt_andDropsTheOthers() {
    TableMetadata patients = schema.getTable(PATIENTS).getMetadata();
    patients.add(column("height").setType(INT).setCubeBins("150,180"));
    patients.alterColumn("height", column("height").setType(DECIMAL));
    assertEquals("150,180", patients.getColumn("height").getCubeBins());
    patients.alterColumn("height", column("height").setType(STRING));
    assertNull(patients.getColumn("height").getCubeBins());
  }

  @ParameterizedTest
  @ValueSource(strings = {"NaN", "1,Infinity", "1,1e400"})
  void aBoundaryThatIsNotAFiniteNumber_isRefusedWhenTheColumnIsSaved(String cubeBins) {
    TableMetadata patients = schema.getTable(PATIENTS).getMetadata();
    Column weight = column("weight").setType(DECIMAL).setCubeBins(cubeBins);
    MolgenisException exception = assertThrows(MolgenisException.class, () -> patients.add(weight));
    assertTrue(exception.getMessage().contains("ascending numbers"), exception.getMessage());
  }
}
