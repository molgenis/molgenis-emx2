package org.molgenis.emx2.datamodels.profiles;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestProfileInheritance {
  private static final String SCHEMA_NAME = TestProfileInheritance.class.getSimpleName();

  private static final String MODEL =
      """
      tableName,tableExtends,tableType,columnName,columnType,key,allowedValues,profiles
      Subject,,,,,,,"Small,Full"
      Subject,,,id,string,1,,"Small,Full"
      Subject,,,diagnoses,module_array,,"Skin,Brain","Small,Full"
      Subject,,,trials,module_array,,"Brain","Small,Full"
      Subject,,,sex,enum,,"Brain,Skin","Small,Full"
      Clinical,Subject,,,,,,"Small,Full"
      Research,Subject,,,,,,Full
      Both,"Clinical,Research",,,,,,"Small,Full"
      Skin,Subject,MODULE,,,,,"Small,Full"
      Skin,,,severity,int,,,"Small,Full"
      Brain,Subject,MODULE,,,,,Full
      Brain,,,score,int,,,Full
      """;

  private Database database;

  @BeforeEach
  void beforeEach() {
    database = TestDatabaseFactory.getTestDatabase();
  }

  private SchemaMetadata createSchema(String model, String... tags) {
    List<Row> rows = new ArrayList<>();
    CsvTableReader.read(new StringReader(model)).forEach(rows::add);
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.migrate(Emx2.fromRowList(SchemaFromProfile.selectRows(rows, List.of(tags))));
    return database.getSchema(SCHEMA_NAME).getMetadata();
  }

  @Test
  void aTableKeepsOnlyTheParentsOfTheSelectedProfile() {
    SchemaMetadata schema = createSchema(MODEL, "Small");

    assertNull(schema.getTableMetadata("Research"));
    assertEquals(List.of("Clinical"), schema.getTableMetadata("Both").getInheritNames());
  }

  @Test
  void aModuleColumnKeepsOnlyTheModulesOfTheSelectedProfile() {
    TableMetadata subject = createSchema(MODEL, "Small").getTableMetadata("Subject");

    assertArrayEquals(new String[] {"Skin"}, subject.getColumn("diagnoses").getAllowedValues());
    assertNull(subject.getColumn("trials"), "an empty list would allow every module");
    assertArrayEquals(new String[] {"Brain", "Skin"}, subject.getColumn("sex").getAllowedValues());
  }

  @Test
  void aProfileWithEveryTableKeepsAllParentsAndModules() {
    SchemaMetadata schema = createSchema(MODEL, "Full");

    assertEquals(
        List.of("Clinical", "Research"), schema.getTableMetadata("Both").getInheritNames());
    assertArrayEquals(
        new String[] {"Skin", "Brain"},
        schema.getTableMetadata("Subject").getColumn("diagnoses").getAllowedValues());
  }

  @Test
  void aTableThatLosesItsOnlyParentIsRefused() {
    String model = MODEL + "Lab,Research,,,,,,Small\n";

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> createSchema(model, "Small"));

    assertTrue(refused.getMessage().contains("Research"), refused.getMessage());
  }

  @Test
  void aParentThatNoModelFileDefinesIsRefused() {
    String model = MODEL.replace("\"Clinical,Research\"", "\"Clinical,Reseach\"");

    MolgenisException refused =
        assertThrows(MolgenisException.class, () -> createSchema(model, "Small"));

    assertTrue(refused.getMessage().contains("Reseach"), refused.getMessage());
  }
}
