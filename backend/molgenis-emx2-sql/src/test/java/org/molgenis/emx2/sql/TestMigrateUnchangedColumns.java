package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;

class TestMigrateUnchangedColumns {
  private static final String SCHEMA_NAME = TestMigrateUnchangedColumns.class.getSimpleName();

  private static Database database;
  private static Schema schema;

  @BeforeEach
  void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    SchemaMetadata initial = new SchemaMetadata();
    initial.create(table("Hospital").add(column("name").setPkey()).add(column("city")));
    initial.create(
        table("Doctor")
            .add(column("id").setPkey())
            .add(column("name"))
            .add(column("hospital").setType(REF).setRefTable("Hospital")));
    initial.create(
        table("Patient")
            .add(column("id").setPkey())
            .add(column("name"))
            .add(column("doctor").setType(REF).setRefTable("Doctor"))
            .add(column("hospitals").setType(REF_ARRAY).setRefTable("Hospital")));
    schema.migrate(initial);
  }

  @Test
  void movingColumnsKeepsTheConstraintsOfTheOtherColumns() {
    List<Long> constraints = constraintIds("Patient");
    List<Long> triggers = triggerIds("Patient");

    schema.migrate(
        currentSchema(
            Map.of(
                "Patient.id", column -> column.setPosition(1),
                "Patient.name", column -> column.setPosition(0))));

    assertEquals(List.of("name", "id", "doctor", "hospitals"), columnNames("Patient"));
    assertEquals(constraints, constraintIds("Patient"));
    assertEquals(triggers, triggerIds("Patient"));
  }

  @Test
  void movingAndRelabelingAReferenceKeepsItsForeignKey() {
    List<Long> constraints = constraintIds("Patient");

    schema.migrate(
        currentSchema(
            Map.of(
                "Patient.name", column -> column.setPosition(2),
                "Patient.doctor", column -> column.setPosition(1).setLabel("Treating doctor"))));

    assertEquals(List.of("id", "doctor", "name", "hospitals"), columnNames("Patient"));
    assertEquals(
        "Treating doctor",
        database
            .getSchema(SCHEMA_NAME)
            .getTable("Patient")
            .getMetadata()
            .getColumn("doctor")
            .getLabel());
    assertEquals(constraints, constraintIds("Patient"));
  }

  @Test
  void changingAReferenceRebuildsItsForeignKey() {
    List<Long> constraints = constraintIds("Doctor");

    schema.migrate(
        currentSchema(Map.of("Doctor.hospital", column -> column.setCascadeDelete(true))));

    assertNotEquals(constraints, constraintIds("Doctor"));
    assertEquals(
        "c",
        jooq()
            .fetchValue(
                "select confdeltype::text from pg_constraint where contype = 'f' and conrelid = {0}::regclass",
                tableIdentifier("Doctor")));
  }

  private static SchemaMetadata currentSchema(Map<String, Consumer<Column>> edits) {
    SchemaMetadata current = new SchemaMetadata();
    for (TableMetadata table : database.getSchema(SCHEMA_NAME).getMetadata().getTables()) {
      TableMetadata copy = table(table.getTableName());
      for (Column column : table.getNonInheritedColumns()) {
        if (!column.isSystemColumn()) {
          Column edited = new Column(column);
          edits.getOrDefault(column.getQualifiedName(), unchanged -> {}).accept(edited);
          copy.add(edited);
        }
      }
      current.create(copy);
    }
    return current;
  }

  private static List<String> columnNames(String tableName) {
    return database
        .getSchema(SCHEMA_NAME)
        .getTable(tableName)
        .getMetadata()
        .getNonInheritedColumns()
        .stream()
        .map(Column::getName)
        .filter(name -> !name.startsWith("mg_"))
        .toList();
  }

  private static List<Long> constraintIds(String tableName) {
    return jooq()
        .fetch(
            "select oid::bigint from pg_constraint where conrelid = {0}::regclass order by oid",
            tableIdentifier(tableName))
        .getValues(0, Long.class);
  }

  private static List<Long> triggerIds(String tableName) {
    return jooq()
        .fetch(
            "select oid::bigint from pg_trigger where tgrelid = {0}::regclass and not tgisinternal order by oid",
            tableIdentifier(tableName))
        .getValues(0, Long.class);
  }

  private static String tableIdentifier(String tableName) {
    return "\"" + SCHEMA_NAME + "\".\"" + tableName + "\"";
  }

  private static DSLContext jooq() {
    return ((SqlDatabase) database).getJooq();
  }
}
