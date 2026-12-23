package org.molgenis.emx2.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class TestImportExportIndexes {

  private static final String SCHEMA_NAME = TestImportExportIndexes.class.getSimpleName();
  private static final String COPY_NAME = SCHEMA_NAME + "_copy";
  private static final String ENTRIES = "instrument,patient; event,instrument,patient";
  private static Database database;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
  }

  @Test
  void indexes_surviveMolgenisCsvExportAndImport() {
    Schema source = database.dropCreateSchema(SCHEMA_NAME);
    source.create(
        table("Patients", column("id").setPkey()),
        table("Instruments", column("id").setPkey()),
        table("Events", column("id").setPkey()),
        table(
            "Records",
            column("patient").setType(REF).setRefTable("Patients").setPkey(),
            column("instrument").setType(REF).setRefTable("Instruments").setPkey(),
            column("event").setType(REF).setRefTable("Events").setPkey()));
    SchemaMetadata merge = new SchemaMetadata();
    merge.create(table("Records").setIndexes(ENTRIES.split(";")));
    source.migrate(merge);

    List<Row> exported = Emx2.toRowList(source.getMetadata());
    assertEquals(
        ENTRIES,
        exported.stream()
            .filter(row -> "Records".equals(row.getString("tableName")))
            .filter(row -> row.getString("columnName") == null)
            .findFirst()
            .orElseThrow()
            .getString("indexes"));

    Schema copy = database.dropCreateSchema(COPY_NAME);
    copy.migrate(Emx2.fromRowList(exported));
    assertEquals(ENTRIES, indexesOf(copy));
    assertEquals(List.of("Records_1_INDEX", "Records_2_INDEX"), declaredIndexNames(COPY_NAME));
  }

  @Test
  void droppedColumn_leavesNoEntryThatBreaksExportAndImport() {
    String name = SCHEMA_NAME + "_dropped";
    Schema source = database.dropCreateSchema(name);
    source.create(
        table("Instruments", column("id").setPkey()),
        table(
            "Records",
            column("id").setPkey(),
            column("kind"),
            column("instrument").setType(REF).setRefTable("Instruments")));
    SchemaMetadata merge = new SchemaMetadata();
    merge.create(table("Records").setIndexes("kind,id", "instrument,id"));
    source.migrate(merge);
    source.getTable("Records").getMetadata().dropColumn("kind");

    Schema copy = database.dropCreateSchema(name + "_copy");
    copy.migrate(Emx2.fromRowList(Emx2.toRowList(source.getMetadata())));
    assertEquals("instrument,id", indexesOf(copy));
  }

  private static String indexesOf(Schema schema) {
    return String.join("; ", schema.getMetadata().getTableMetadata("Records").getIndexes());
  }

  private static List<String> declaredIndexNames(String schemaName) {
    return ((SqlDatabase) database)
        .getJooq()
        .fetch(
            "select indexname from pg_indexes where schemaname = ? and indexname like '%\\_INDEX' order by indexname",
            schemaName)
        .getValues("indexname", String.class);
  }
}
