package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Constants.SYSTEM_SCHEMA;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.SelectColumn.s;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.sql.TestDatabaseFactory;
import org.molgenis.emx2.tasks.Task;
import org.molgenis.emx2.tasks.TaskServiceInDatabase;
import org.molgenis.emx2.tasks.TaskStatus;

@Tag("slow")
class OmopScriptsInstallTest {

  private static final String SCHEMA = OmopScriptsInstallTest.class.getSimpleName();
  private static Database database;

  @BeforeAll
  static void createTwice() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    new TaskServiceInDatabase(SYSTEM_SCHEMA, () -> null);
    for (int round = 0; round < 2; round++) {
      database.dropSchemaIfExists(SCHEMA);
      Task task =
          DataModels.Profile.OMOP_CDM_V5_4.getImportTask(database, SCHEMA, "scripts test", false);
      task.run();
      assertEquals(TaskStatus.COMPLETED, task.getStatus(), task.getDescription());
    }
  }

  @ParameterizedTest
  @CsvSource({
    "omop-to-userfriendly,--source <omop database> --target <new database>",
    "omop-to-catalogue,--source <omop database> --target <new catalogue>"
  })
  void creatingTheSchemaTwiceLeavesTheScriptRowOnceWithItsZip(String scriptName, String parameters)
      throws Exception {
    List<Row> rows =
        database.getSchema(SYSTEM_SCHEMA).query("Scripts").retrieveRows().stream()
            .filter(row -> scriptName.equals(row.getString("name")))
            .toList();
    assertEquals(1, rows.size());
    assertEquals("python", rows.get(0).getString("type"));
    assertEquals("requests>=2.31", rows.get(0).getString("dependencies"));
    assertEquals(parameters, rows.get(0).getString("parameters"));

    Row withFile =
        database
            .getSchema(SYSTEM_SCHEMA)
            .query("Scripts")
            .select(s("name"), s("extraFile", s("contents")))
            .where(f("name", Operator.EQUALS, scriptName))
            .retrieveRows()
            .get(0);
    byte[] zip = withFile.getBinary("extraFile_contents");
    assertNotNull(zip);
    List<String> entries = new ArrayList<>();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        entries.add(entry.getName());
      }
    }
    assertTrue(entries.contains("omop/__init__.py"), entries.toString());
    assertTrue(
        entries.stream().noneMatch(name -> name.contains("__pycache__")), entries.toString());
  }
}
