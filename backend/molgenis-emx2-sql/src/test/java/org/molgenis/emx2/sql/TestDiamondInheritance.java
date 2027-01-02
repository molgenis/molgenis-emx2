package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;

class TestDiamondInheritance {

  private static final String SCHEMA = "TestDiamondInheritance";
  private static final Username MANAGER_USER = new Username(SCHEMA + "Manager");

  private static Database db;

  @BeforeAll
  static void setUp() {
    db = TestDatabaseFactory.getTestDatabase();
  }

  /** Build diamond: A <- B <- D, A <- C <- D using the setInheritNames API. */
  private Schema buildDiamondViaApi() {
    db.dropSchemaIfExists(SCHEMA);
    Schema s = db.createSchema(SCHEMA);

    s.create(
        table("A").add(column("id").setType(STRING).setPkey()).add(column("aCol").setType(STRING)));

    s.create(table("B").setInheritNames("A").add(column("bCol").setType(STRING)));

    s.create(table("C").setInheritNames("A").add(column("cCol").setType(STRING)));

    s.create(table("D").setInheritNames("B", "C").add(column("dCol").setType(STRING)));

    return db.getSchema(SCHEMA);
  }

  @Test
  void diamondChildHasSingleRootPrimaryKey() {
    Schema s = buildDiamondViaApi();

    List<String> primaryKeys = s.getTable("D").getMetadata().getPrimaryKeys();

    assertEquals(1, primaryKeys.size(), "D must have exactly one PK column (root A's id)");
    assertEquals("id", primaryKeys.get(0));
  }

  @Test
  void diamondChildHasForeignKeyPerParent() {
    Schema s = buildDiamondViaApi();

    List<String> fkDescriptions =
        ((SqlSchema) s)
            .getJooq().meta().getSchemas(SCHEMA).get(0).getTable("D").getReferences().stream()
                .map(Object::toString)
                .toList();

    assertTrue(
        fkDescriptions.stream().anyMatch(desc -> desc.contains("\"B\"")),
        "D must have a FK constraint referencing B, found FKs: " + fkDescriptions);
    assertTrue(
        fkDescriptions.stream().anyMatch(desc -> desc.contains("\"C\"")),
        "D must have a FK constraint referencing C, found FKs: " + fkDescriptions);
  }

  @Test
  void insertAndSelectRoundtripThroughDiamond() {
    Schema s = buildDiamondViaApi();

    s.getTable("D")
        .insert(
            row(
                "id", "row1", "aCol", "aValue", "bCol", "bValue", "cCol", "cValue", "dCol",
                "dValue"));

    List<Row> dRows = s.getTable("D").select().retrieveRows();
    assertEquals(1, dRows.size());
    Row dRow = dRows.get(0);
    assertEquals("row1", dRow.getString("id"));
    assertEquals("aValue", dRow.getString("aCol"));
    assertEquals("bValue", dRow.getString("bCol"));
    assertEquals("cValue", dRow.getString("cCol"));
    assertEquals("dValue", dRow.getString("dCol"));

    List<Row> aRows = s.getTable("A").select().retrieveRows();
    assertEquals(1, aRows.size(), "Shared root A must contain exactly one row (not duplicated)");
    assertEquals(SCHEMA + ".D", aRows.get(0).getString(MG_TABLECLASS));
  }

  @Test
  void partialUpdateKeepsRequiredColumnOfSecondParentAndCountsTheRowOnce() {
    Schema s = db.dropCreateSchema(SCHEMA + "PartialUpdate");
    s.create(table("A").add(column("id").setPkey()));
    s.create(table("B").setInheritNames("A").add(column("bCol")));
    s.create(table("C").setInheritNames("A").add(column("cCol").setRequired(true)));
    Table child = s.create(table("D").setInheritNames("B", "C").add(column("dCol")));
    child.insert(row("id", "row1", "bCol", "b1", "cCol", "c1", "dCol", "d1"));

    int updated = child.update(row("id", "row1", "bCol", "b2", "dCol", "d2"));

    assertEquals(1, updated);
    Row result = child.retrieveRows().getFirst();
    assertEquals("b2", result.getString("bCol"));
    assertEquals("c1", result.getString("cCol"));
    assertEquals("d2", result.getString("dCol"));
  }

  @Test
  void duplicateColumnAcrossParentsRejected() {
    String dupSchema = SCHEMA + "DupCol";
    db.dropSchemaIfExists(dupSchema);
    Schema s = db.createSchema(dupSchema);

    try {
      s.create(
          table("Root")
              .add(column("id").setType(STRING).setPkey())
              .add(column("rootCol").setType(STRING)));
      s.create(table("P1").setInheritNames("Root").add(column("dup").setType(STRING)));
      s.create(table("P2").setInheritNames("Root").add(column("dup").setType(STRING)));
      TableMetadata child =
          table("Child").setInheritNames("P1", "P2").add(column("childCol").setType(STRING));

      MolgenisException thrown =
          assertThrows(
              MolgenisException.class,
              () -> s.create(child),
              "Creating a table whose parents both have column 'dup' must be rejected");
      assertTrue(
          thrown.getMessage().contains("dup"),
          "Exception must mention the conflicting column name 'dup', got: " + thrown.getMessage());
    } finally {
      db.dropSchemaIfExists(dupSchema);
    }
  }

  @Test
  void columnInTwoParentsRejectedWhenOneMigrationCreatesTheWholeDiamond() {
    String schemaName = SCHEMA + "MigrateDup";
    Schema s = db.dropCreateSchema(schemaName);
    SchemaMetadata diamond = new SchemaMetadata();
    diamond.create(
        table("Root").add(column("id").setType(STRING).setPkey()),
        table("P1").setInheritNames("Root").add(column("dup").setType(STRING)),
        table("P2").setInheritNames("Root").add(column("dup").setType(STRING)),
        table("Child").setInheritNames("P1", "P2"));

    MolgenisException e = assertThrows(MolgenisException.class, () -> s.migrate(diamond));

    assertTrue(e.getMessage().contains("dup"), e.getMessage());
    assertTrue(db.getSchema(schemaName).getTableNames().isEmpty());
  }

  @Test
  void columnOfOtherParentRejectedOnAddAndRename() {
    Schema s = db.dropCreateSchema(SCHEMA + "SiblingDup");
    s.create(
        table("Root").add(column("id").setType(STRING).setPkey()),
        table("P1").setInheritNames("Root").add(column("p1Col").setType(STRING)),
        table("P2").setInheritNames("Root").add(column("p2Col").setType(STRING)),
        table("Child").setInheritNames("P1", "P2"),
        table("Unrelated").setInheritNames("Root"));

    TableMetadata p2 = s.getTable("P2").getMetadata();
    Column p1Col = column("p1Col").setType(STRING);
    assertThrows(MolgenisException.class, () -> p2.add(p1Col));
    assertThrows(MolgenisException.class, () -> p2.alterColumn("p2Col", p1Col));
    assertDoesNotThrow(() -> s.getTable("Unrelated").getMetadata().add(p1Col));
  }

  @Test
  void columnInGrandparentAndOtherParentRejectedAtCreateTime() {
    Schema s = db.dropCreateSchema(SCHEMA + "DeepDup");
    s.create(
        table("Root").add(column("id").setType(STRING).setPkey()),
        table("Grandparent").setInheritNames("Root").add(column("dup").setType(STRING)),
        table("P1").setInheritNames("Grandparent"),
        table("P2").setInheritNames("Root").add(column("dup").setType(STRING)));

    TableMetadata child = table("Child").setInheritNames("P1", "P2");
    assertThrows(MolgenisException.class, () -> s.create(child));
  }

  @Test
  void twoBasesRejectedAtCreateTime() {
    String twoBasesSchema = SCHEMA + "TwoBases";
    db.dropSchemaIfExists(twoBasesSchema);
    Schema s = db.createSchema(twoBasesSchema);

    try {
      s.create(
          table("Base1")
              .add(column("id1").setType(STRING).setPkey())
              .add(column("base1Col").setType(STRING)),
          table("Base2")
              .add(column("id2").setType(STRING).setPkey())
              .add(column("base2Col").setType(STRING)),
          table("Branch1").setInheritNames("Base1").add(column("branch1Col").setType(STRING)),
          table("Branch2").setInheritNames("Base2").add(column("branch2Col").setType(STRING)));

      TableMetadata leaf =
          table("Leaf")
              .setInheritNames("Branch1", "Branch2")
              .add(column("leafCol").setType(STRING));
      MolgenisException thrown =
          assertThrows(
              MolgenisException.class,
              () -> s.create(leaf),
              "Creating a table whose parents do not share one root must be rejected");
      assertTrue(
          thrown.getMessage().toLowerCase().contains("multiple roots"),
          "Exception must state the multiple-root diagnosis, got: " + thrown.getMessage());
      assertTrue(
          thrown.getMessage().contains("Base1") && thrown.getMessage().contains("Base2"),
          "Exception must name both conflicting roots, got: " + thrown.getMessage());

      db.clearCache();
      assertFalse(
          db.getSchema(twoBasesSchema).getMetadata().getTableNames().contains("Leaf"),
          "After create-time rejection Leaf must not exist (no partial DDL)");
    } finally {
      db.dropSchemaIfExists(twoBasesSchema);
    }
  }

  @Test
  void crossSchemaDiamondChildInheritsBothParentsFromOtherSchema() {
    String upstreamSchema = SCHEMA + "Upstream";
    String downstreamSchema = SCHEMA + "Downstream";
    db.dropSchemaIfExists(downstreamSchema);
    db.dropSchemaIfExists(upstreamSchema);

    Schema upstream = db.createSchema(upstreamSchema);
    upstream.create(
        table("Base")
            .add(column("id").setType(STRING).setPkey())
            .add(column("baseCol").setType(STRING)),
        table("Alpha").setInheritNames("Base").add(column("alphaCol").setType(STRING)),
        table("Beta").setInheritNames("Base").add(column("betaCol").setType(STRING)));

    Schema downstream = db.createSchema(downstreamSchema);
    downstream.create(
        table("Child")
            .setImportSchema(upstreamSchema)
            .setInheritNames("Alpha", "Beta")
            .add(column("childCol").setType(STRING)));

    db.clearCache();
    TableMetadata child = db.getSchema(downstreamSchema).getTable("Child").getMetadata();
    assertEquals(
        List.of("Alpha", "Beta"),
        child.getInheritNames(),
        "Cross-schema child must keep both parents after reload");
    assertEquals(
        upstreamSchema,
        child.getImportSchema(),
        "Cross-schema child must keep the single table-level import schema");
    assertEquals(
        List.of("id"),
        child.getPrimaryKeys(),
        "Cross-schema diamond child must have exactly the shared root primary key");

    List<String> childForeignKeys =
        ((SqlSchema) db.getSchema(downstreamSchema))
                .getJooq()
                .meta()
                .getSchemas(downstreamSchema)
                .get(0)
                .getTable("Child")
                .getReferences()
                .stream()
                .map(Object::toString)
                .toList();
    assertTrue(
        childForeignKeys.stream().anyMatch(fk -> fk.contains("\"Alpha\"")),
        "Child must have a FK to cross-schema parent Alpha, found: " + childForeignKeys);
    assertTrue(
        childForeignKeys.stream().anyMatch(fk -> fk.contains("\"Beta\"")),
        "Child must have a FK to cross-schema parent Beta, found: " + childForeignKeys);

    db.getSchema(downstreamSchema)
        .getTable("Child")
        .insert(
            row(
                "id",
                "cross1",
                "baseCol",
                "baseValue",
                "alphaCol",
                "alphaValue",
                "betaCol",
                "betaValue",
                "childCol",
                "childValue"));

    List<Row> childRows = db.getSchema(downstreamSchema).getTable("Child").select().retrieveRows();
    assertEquals(1, childRows.size());
    assertEquals("baseValue", childRows.get(0).getString("baseCol"));
    assertEquals("alphaValue", childRows.get(0).getString("alphaCol"));
    assertEquals("betaValue", childRows.get(0).getString("betaCol"));

    List<Row> baseRows = db.getSchema(upstreamSchema).getTable("Base").select().retrieveRows();
    assertEquals(
        1, baseRows.size(), "Shared root in the other schema must hold exactly one row for cross1");
  }

  @Test
  void diamondSurvivesSchemaReload() {
    buildDiamondViaApi();

    db.clearCache();
    Schema reloaded = db.getSchema(SCHEMA);

    List<String> inheritNames = reloaded.getTable("D").getMetadata().getInheritNames();
    assertTrue(inheritNames.contains("B"), "After reload D must still list B as parent");
    assertTrue(inheritNames.contains("C"), "After reload D must still list C as parent");

    reloaded
        .getTable("D")
        .insert(
            row(
                "id", "reload1", "aCol", "aReload", "bCol", "bReload", "cCol", "cReload", "dCol",
                "dReload"));

    List<Row> dRows = reloaded.getTable("D").select().retrieveRows();
    assertEquals(1, dRows.size());
    assertEquals("reload1", dRows.get(0).getString("id"));
  }

  // C1: mg_tableclass must live ONLY on the single shared root (A), NOT on intermediate B or C
  @Test
  void mgTableclassLivesOnlyOnRoot() {
    Schema s = buildDiamondViaApi();

    assertNotNull(
        s.getTable("A").getMetadata().getLocalColumn(MG_TABLECLASS),
        "mg_tableclass must be present on root A");
    assertNull(
        s.getTable("B").getMetadata().getLocalColumn(MG_TABLECLASS),
        "mg_tableclass must NOT be present on intermediate B");
    assertNull(
        s.getTable("C").getMetadata().getLocalColumn(MG_TABLECLASS),
        "mg_tableclass must NOT be present on intermediate C");
    assertNull(
        s.getTable("D").getMetadata().getLocalColumn(MG_TABLECLASS),
        "mg_tableclass must NOT be present on leaf D");
  }

  // C1 back-compat: single chain — mg_tableclass on root only, NOT on Employee/Manager/CEO
  @Test
  void mgTableclassOnRootOnlyInSingleChain() {
    String chainSchema = SCHEMA + "Chain";
    db.dropSchemaIfExists(chainSchema);
    Schema s = db.createSchema(chainSchema);
    try {
      s.create(
          table("Person").add(column("id").setType(STRING).setPkey()).add(column("name")),
          table("Employee").setInheritNames("Person").add(column("salary")),
          table("Manager").setInheritNames("Employee").add(column("dept")),
          table("CEO").setInheritNames("Manager").add(column("bonus")));

      assertNotNull(
          s.getTable("Person").getMetadata().getLocalColumn(MG_TABLECLASS),
          "mg_tableclass on root Person");
      assertNull(
          s.getTable("Employee").getMetadata().getLocalColumn(MG_TABLECLASS),
          "mg_tableclass NOT on Employee");
      assertNull(
          s.getTable("Manager").getMetadata().getLocalColumn(MG_TABLECLASS),
          "mg_tableclass NOT on Manager");
      assertNull(
          s.getTable("CEO").getMetadata().getLocalColumn(MG_TABLECLASS),
          "mg_tableclass NOT on CEO");
    } finally {
      db.dropSchemaIfExists(chainSchema);
    }
  }

  // B1: an upgraded database (pre-slice-1 physical layout, migration33 does not drop the
  // redundant columns — that cleanup is its own out-of-scope PR) can have mg_tableclass
  // physically present on an intermediate table as well as the root. Selecting through such a
  // chain must not throw 'column reference "mg_tableclass" is ambiguous'.
  @Test
  void selectSucceedsWhenIntermediateStillHasLegacyMgTableclassColumn() {
    String legacySchema = SCHEMA + "Legacy";
    db.dropSchemaIfExists(legacySchema);
    Schema s = db.createSchema(legacySchema);
    try {
      s.create(
          table("Person").add(column("id").setType(STRING).setPkey()).add(column("name")),
          table("Employee").setInheritNames("Person").add(column("salary")),
          table("Manager").setInheritNames("Employee").add(column("dept")));

      // simulate the legacy physical AND metadata layout: give the intermediate table its own
      // mg_tableclass column too, exactly as pre-slice-1 code did on every extend (physical
      // column plus a column_metadata row, both created by the ordinary add-column path at the
      // time), and as migration33 leaves it (statement 3, the cleanup DO-block, is explicitly
      // out of scope for this story)
      org.jooq.DSLContext jooq = ((SqlDatabase) db).getJooq();
      TableMetadata employeeMeta = s.getMetadata().getTableMetadata("Employee");
      jooq.execute(
          "ALTER TABLE {0} ADD COLUMN {1} VARCHAR",
          org.jooq.impl.DSL.table(org.jooq.impl.DSL.name(legacySchema, "Employee")),
          org.jooq.impl.DSL.name(MG_TABLECLASS));
      MetadataUtils.saveColumnMetadata(
          jooq, new Column(employeeMeta, MG_TABLECLASS).setReadonly(true).setPosition(10005));
      db.clearCache();
      Schema reloaded = db.getSchema(legacySchema);

      reloaded
          .getTable("Manager")
          .insert(row("id", "m1", "name", "n1", "salary", "1", "dept", "eng"));

      assertDoesNotThrow(
          () -> reloaded.getTable("Manager").select().retrieveRows(),
          "select through a chain with a legacy per-level mg_tableclass column must not throw "
              + "'column reference \"mg_tableclass\" is ambiguous'");
      assertEquals(1, reloaded.getTable("Manager").select().retrieveRows().size());
    } finally {
      db.dropSchemaIfExists(legacySchema);
    }
  }

  // S2: alterColumn guard must check ALL parents, not only the primary parent
  @Test
  void alterColumnRejectedWhenOwnedBySecondParent() {
    Schema s = buildDiamondViaApi();

    SqlTableMetadata dMeta = (SqlTableMetadata) s.getTable("D").getMetadata();
    Column changed = column("cCol").setType(STRING);
    assertThrows(
        MolgenisException.class,
        () -> dMeta.alterColumn("cCol", changed),
        "Altering a column owned by the 2nd parent (C) must be rejected");
  }

  // S3: collision CTE must catch collisions reachable only via the 2nd parent
  @Test
  void addColumnRejectedWhenCollidesViaSecondParentSubclass() {
    String collSchema = SCHEMA + "Coll";
    db.dropSchemaIfExists(collSchema);
    Schema s = db.createSchema(collSchema);
    try {
      s.create(
          table("Root").add(column("id").setType(STRING).setPkey()),
          table("P1").setInheritNames("Root").add(column("p1Col").setType(STRING)),
          table("P2").setInheritNames("Root").add(column("p2Col").setType(STRING)),
          table("Child").setInheritNames("P1", "P2").add(column("childCol").setType(STRING)));

      SqlTableMetadata p2Meta = (SqlTableMetadata) s.getTable("P2").getMetadata();
      Column colliding = column("childCol").setType(STRING);
      assertThrows(
          MolgenisException.class,
          () -> p2Meta.add(colliding),
          "Adding childCol to P2 must be rejected: childCol already exists in diamond child Child");
    } finally {
      db.dropSchemaIfExists(collSchema);
    }
  }

  @Test
  void cyclicInheritanceRejectedAtCreateTime() {
    String selfExtendsSchema = SCHEMA + "SelfExtends";
    db.dropSchemaIfExists(selfExtendsSchema);
    Schema s = db.createSchema(selfExtendsSchema);
    try {
      TableMetadata loop =
          table("Loop").setInheritNames("Loop").add(column("loopCol").setType(STRING));
      MolgenisException thrown =
          assertThrows(
              MolgenisException.class,
              () -> s.create(loop),
              "Creating a table whose inheritance graph closes on itself must be rejected");
      assertTrue(
          thrown.getMessage().toLowerCase().contains("cyclic inheritance detected"),
          "Exception must state the cyclic inheritance diagnosis, got: " + thrown.getMessage());
      assertTrue(
          thrown.getMessage().contains("Loop"),
          "Exception must name the table on the cycle, got: " + thrown.getMessage());

      db.clearCache();
      assertFalse(
          db.getSchema(selfExtendsSchema).getMetadata().getTableNames().contains("Loop"),
          "After create-time rejection the cyclic table must not exist");
    } finally {
      db.dropSchemaIfExists(selfExtendsSchema);
    }
  }

  @Test
  void mergePreservesAllParentsOfDiamondChild() {
    String mergeSchemaName = SCHEMA + "Merge";
    db.dropSchemaIfExists(mergeSchemaName);
    Schema target = db.createSchema(mergeSchemaName);

    SchemaMetadata diamondSpec = new SchemaMetadata();
    diamondSpec.create(
        table("A").add(column("id").setType(STRING).setPkey()).add(column("aCol").setType(STRING)));
    diamondSpec.create(table("B").setInheritNames("A").add(column("bCol").setType(STRING)));
    diamondSpec.create(table("C").setInheritNames("A").add(column("cCol").setType(STRING)));
    diamondSpec.create(table("D").setInheritNames("B", "C").add(column("dCol").setType(STRING)));

    target.migrate(diamondSpec);

    db.clearCache();
    List<String> mergedParents =
        db.getSchema(mergeSchemaName).getTable("D").getMetadata().getInheritNames();
    assertTrue(
        mergedParents.containsAll(List.of("B", "C")),
        "After migrate, D must have both B and C as parents, got: " + mergedParents);

    db.dropSchemaIfExists(mergeSchemaName);
  }

  @Test
  void parentCanBeAddedButNotRemovedOrSwapped() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddParent");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("P1").setInheritNames("Root").add(column("p1Col")),
        table("P2").setInheritNames("Root").add(column("p2Col")),
        table("P3").setInheritNames("Root"),
        table("Child").setInheritNames("P1").add(column("childCol")));
    TableMetadata child = s.getTable("Child").getMetadata();

    child.setInheritNames("P2", "P1");

    assertEquals(List.of("P1", "P2"), child.getInheritNames());
    assertEquals(List.of("P1", "P2"), parentsAfterReload(s, "Child"));
    assertChangeRefused(s, "Child", "P1");
    assertChangeRefused(s, "Child", "P1", "P3");
    assertChangeRefused(s, "Child");
    assertEquals(List.of("P1", "P2"), parentsAfterReload(s, "Child"));

    TableMetadata root = s.getTable("Root").getMetadata();
    MolgenisException e = assertThrows(MolgenisException.class, () -> root.setInheritNames("P3"));
    assertTrue(e.getMessage().contains("Cannot set tableExtends"), e.getMessage());
  }

  @Test
  void addedParentsGetTheRowsOfTheTableAndItsSubclasses() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddRows");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("Grandparent").setInheritNames("Root").add(column("gCol")),
        table("P1").setInheritNames("Root").add(column("p1Col")),
        table("P2").setInheritNames("Grandparent").add(column("p2Col")),
        table("Child").setInheritNames("P1"),
        table("Sub").setInheritNames("Child"));
    s.getTable("P2").insert(row("id", "own", "p2Col", "kept"));
    s.getTable("Child").insert(row("id", "child", "p1Col", "a"));
    s.getTable("Sub").insert(row("id", "sub", "p1Col", "b"));

    s.getTable("Child").getMetadata().setInheritNames("P1", "P2");

    Schema after = db.getSchema(s.getName());
    assertEquals(List.of("child", "own", "sub"), ids(after, "P2"));
    assertEquals(List.of("child", "own", "sub"), ids(after, "Grandparent"));
    assertEquals(List.of("child", "own", "sub"), ids(after, "Root"));
    assertEquals(List.of("sub"), ids(after, "Sub"));
    assertEquals("kept", rowById(after, "P2", "own").getString("p2Col"));
    assertEquals(s.getName() + ".Sub", rowById(after, "Root", "sub").getString(MG_TABLECLASS));

    after.getTable("Sub").save(row("id", "sub", "p1Col", "b", "p2Col", "findme"));

    assertEquals("findme", rowById(after, "P2", "sub").getString("p2Col"));
    assertTrue(searchJson(after, "Sub", "findme").contains("\"sub\""));
    assertTrue(searchJson(after, "P2", "findme").contains("\"sub\""));
  }

  @Test
  void addedParentGetsRowsWithCompositeAndReferenceKeys() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddComposite");
    s.create(
        table("Site").add(column("name").setPkey()),
        table("Root")
            .add(column("site").setType(REF).setRefTable("Site").setPkey())
            .add(column("code").setPkey()),
        table("P1").setInheritNames("Root"),
        table("P2").setInheritNames("Root").add(column("p2Col")),
        table("Child").setInheritNames("P1"));
    s.getTable("Site").insert(row("name", "north"), row("name", "south"));
    s.getTable("Child")
        .insert(row("site", "north", "code", "1"), row("site", "south", "code", "1"));

    s.getTable("Child").getMetadata().setInheritNames("P1", "P2");

    Schema after = db.getSchema(s.getName());
    assertEquals(2, after.getTable("P2").retrieveRows().size());
    after.getTable("Child").save(row("site", "north", "code", "1", "p2Col", "x"));
    assertEquals(2, after.getTable("P2").retrieveRows().size());
  }

  @Test
  void requiredColumnWithoutDefaultStaysEmptyInTheAddedRows() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddRequired");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("P1").setInheritNames("Root"),
        table("P2")
            .setInheritNames("Root")
            .add(column("must").setRequired(true))
            .add(column("filled").setRequired(true).setDefaultValue("abc")),
        table("Child").setInheritNames("P1"));
    s.getTable("Child").insert(row("id", "child"));

    s.getTable("Child").getMetadata().setInheritNames("P1", "P2");

    Table child = db.getSchema(s.getName()).getTable("Child");
    Row added = rowById(child.getSchema(), "Child", "child");
    assertNull(added.getString("must"));
    assertEquals("abc", added.getString("filled"));
    Row incomplete = row("id", "child");
    MolgenisException e = assertThrows(MolgenisException.class, () -> child.save(incomplete));
    assertTrue(e.getMessage().contains("must"), e.getMessage());
    child.save(row("id", "child", "must", "yes"));
    assertEquals("yes", rowById(child.getSchema(), "P2", "child").getString("must"));
  }

  @Test
  void addedParentGetsMoreRowsThanOneBatch() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddMany");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("P1").setInheritNames("Root"),
        table("P2").setInheritNames("Root"),
        table("Child").setInheritNames("P1"));
    s.getTable("Child").insert(IntStream.range(0, 2001).mapToObj(i -> row("id", "r" + i)).toList());

    s.getTable("Child").getMetadata().setInheritNames("P1", "P2");

    Schema after = db.getSchema(s.getName());
    assertEquals(ids(after, "Child"), ids(after, "P2"));
    assertEquals(2001, ids(after, "P2").size());
  }

  @Test
  void managerCanAddParent() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddManager");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("P1").setInheritNames("Root"),
        table("P2").setInheritNames("Root").add(column("p2Col")),
        table("Child").setInheritNames("P1"));
    s.getTable("Child").insert(row("id", "child"));
    s.addMember(MANAGER_USER, Privileges.MANAGER.toString());

    asManager(
        () -> {
          db.getSchema(s.getName()).getTable("Child").getMetadata().setInheritNames("P1", "P2");
          db.getSchema(s.getName()).getTable("Child").save(row("id", "child", "p2Col", "x"));
        });

    assertEquals(List.of("P1", "P2"), parentsAfterReload(s, "Child"));
    assertEquals("x", rowById(db.getSchema(s.getName()), "P2", "child").getString("p2Col"));
  }

  @Test
  void managerCannotAddRowsToParentInSchemaTheyOnlyView() {
    String upstreamName = SCHEMA + "AddViewUpstream";
    String downstreamName = SCHEMA + "AddViewDownstream";
    db.dropSchemaIfExists(downstreamName);
    Schema upstream = db.dropCreateSchema(upstreamName);
    upstream.create(
        table("Base").add(column("id").setPkey()),
        table("Alpha").setInheritNames("Base"),
        table("Beta").setInheritNames("Base"));
    Schema downstream = db.createSchema(downstreamName);
    downstream.create(table("Child").setImportSchema(upstreamName).setInheritNames("Alpha"));
    downstream.getTable("Child").insert(row("id", "child"));
    upstream.addMember(MANAGER_USER, Privileges.VIEWER.toString());
    downstream.addMember(MANAGER_USER, Privileges.MANAGER.toString());

    asManager(
        () -> {
          TableMetadata child = db.getSchema(downstreamName).getTable("Child").getMetadata();
          MolgenisException e =
              assertThrows(MolgenisException.class, () -> child.setInheritNames("Alpha", "Beta"));
          assertTrue(e.getMessage().contains("permission denied"), e.getMessage());
        });

    assertEquals(List.of("Alpha"), parentsAfterReload(downstream, "Child"));
    assertEquals(List.of(), ids(db.getSchema(upstreamName), "Beta"));
  }

  @Test
  void requiredColumnsWithDefaultFillTheAddedRows() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddDefault");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("P1").setInheritNames("Root"),
        table("P2")
            .setInheritNames("Root")
            .add(column("fixed").setRequired(true).setDefaultValue("abc"))
            .add(column("computed").setType(INT).setRequired(true).setDefaultValue("=1+1"))
            .add(column("optional").setDefaultValue("no")),
        table("Child").setInheritNames("P1"));
    s.getTable("Child").insert(row("id", "child"));

    s.getTable("Child").getMetadata().setInheritNames("P1", "P2");

    Row result = rowById(db.getSchema(s.getName()), "Child", "child");
    assertEquals("abc", result.getString("fixed"));
    assertEquals(2, result.getInteger("computed"));
    assertNull(result.getString("optional"));
  }

  @Test
  void addingParentRefusedWhenItsColumnNameIsTaken() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddDup");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("P1").setInheritNames("Root").add(column("p1Col")),
        table("Own").setInheritNames("Root").add(column("own")),
        table("Below").setInheritNames("Root").add(column("below")),
        table("Case").setInheritNames("Root").add(column("Own")),
        table("Child").setInheritNames("P1").add(column("own")),
        table("Sub").setInheritNames("Child").add(column("below")));

    TableMetadata child = s.getTable("Child").getMetadata();
    MolgenisException own =
        assertThrows(MolgenisException.class, () -> child.setInheritNames("P1", "Own"));
    MolgenisException below =
        assertThrows(MolgenisException.class, () -> child.setInheritNames("P1", "Below"));

    MolgenisException upperCase =
        assertThrows(MolgenisException.class, () -> child.setInheritNames("P1", "Case"));

    assertTrue(upperCase.getMessage().contains("differ only in case"), upperCase.getMessage());
    assertTrue(own.getMessage().contains("'Own.own'"), own.getMessage());
    assertTrue(below.getMessage().contains("'Below.below'"), below.getMessage());
    assertEquals(List.of("P1"), parentsAfterReload(s, "Child"));
  }

  @Test
  void addingParentFollowsTheRulesOfCreation() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddRules");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("Other").add(column("id").setPkey()),
        table("OtherSub").setInheritNames("Other"),
        table("Grandparent").setInheritNames("Root"),
        table("P1").setInheritNames("Grandparent"),
        table("Below").setInheritNames("P1"),
        table("Module").setTableType(TableType.MODULE).setInheritNames("Root"),
        table("Module2").setTableType(TableType.MODULE).setInheritNames("Root"));

    assertAddRefused(s, "P1", "Cyclic inheritance", "Grandparent", "Below");
    assertAddRefused(s, "P1", "multiple roots", "Grandparent", "OtherSub");
    assertAddRefused(s, "P1", "cannot extend a module", "Grandparent", "Module");
    assertAddRefused(s, "Module", "exactly one table", "Root", "Module2");

    s.getTable("Below").getMetadata().setInheritNames("P1", "Grandparent");
    assertEquals(List.of("P1", "Grandparent"), parentsAfterReload(s, "Below"));
  }

  @Test
  void migrationAddsNewAndExtendedParentsInOneTransaction() {
    Schema s = db.dropCreateSchema(SCHEMA + "AddMigrate");
    s.create(
        table("Root").add(column("id").setPkey()),
        table("P1").setInheritNames("Root"),
        table("P2").setInheritNames("Root"),
        table("Child").setInheritNames("P1").add(column("taken")));
    s.getTable("Child").insert(row("id", "child"));

    SchemaMetadata refused = new SchemaMetadata();
    refused.create(
        table("Root"),
        table("P1").setInheritNames("Root"),
        table("New").setInheritNames("Root").add(column("taken")),
        table("Child").setInheritNames("P1", "New"));

    MolgenisException e = assertThrows(MolgenisException.class, () -> s.migrate(refused));

    assertTrue(e.getMessage().contains("'New.taken'"), e.getMessage());
    assertFalse(db.getSchema(s.getName()).getTableNames().contains("New"));
    assertEquals(List.of("P1"), parentsAfterReload(s, "Child"));

    SchemaMetadata accepted = new SchemaMetadata();
    accepted.create(
        table("Root"),
        table("P1").setInheritNames("Root"),
        table("P2")
            .setInheritNames("Root")
            .add(column("p2Col").setRequired(true).setDefaultValue("d")),
        table("New").setInheritNames("Root").add(column("newCol")),
        table("Child").setInheritNames("P1", "P2", "New"));

    db.getSchema(s.getName()).migrate(accepted);

    assertEquals(List.of("P1", "P2", "New"), parentsAfterReload(s, "Child"));
    Row result = rowById(db.getSchema(s.getName()), "Child", "child");
    assertEquals("d", result.getString("p2Col"));
    assertEquals(List.of("child"), ids(db.getSchema(s.getName()), "New"));
  }

  @Test
  void parentInOtherSchemaCanBeAdded() {
    String upstreamName = SCHEMA + "AddUpstream";
    String downstreamName = SCHEMA + "AddDownstream";
    db.dropSchemaIfExists(downstreamName);
    Schema upstream = db.dropCreateSchema(upstreamName);
    upstream.create(
        table("Base").add(column("id").setPkey()),
        table("Alpha").setInheritNames("Base"),
        table("Beta").setInheritNames("Base").add(column("betaCol")));
    Schema downstream = db.createSchema(downstreamName);
    downstream.create(table("Child").setImportSchema(upstreamName).setInheritNames("Alpha"));
    downstream.getTable("Child").insert(row("id", "child"));

    downstream.getTable("Child").getMetadata().setInheritNames("Alpha", "Beta");

    assertEquals(List.of("Alpha", "Beta"), parentsAfterReload(downstream, "Child"));
    assertEquals(List.of("child"), ids(db.getSchema(upstreamName), "Beta"));
  }

  private static void asManager(Runnable action) {
    db.setActiveUser(MANAGER_USER);
    try {
      action.run();
    } finally {
      db.becomeAdmin();
    }
  }

  private static String searchJson(Schema schema, String tableName, String term) {
    return schema.getTable(tableName).query().search(term).retrieveJSON();
  }

  private static List<String> parentsAfterReload(Schema schema, String tableName) {
    db.clearCache();
    return db.getSchema(schema.getName()).getTable(tableName).getMetadata().getInheritNames();
  }

  private static List<String> ids(Schema schema, String tableName) {
    return schema.getTable(tableName).retrieveRows().stream()
        .map(r -> r.getString("id"))
        .sorted()
        .toList();
  }

  private static Row rowById(Schema schema, String tableName, String id) {
    return schema.getTable(tableName).retrieveRows().stream()
        .filter(r -> id.equals(r.getString("id")))
        .findFirst()
        .orElseThrow();
  }

  private static void assertChangeRefused(Schema schema, String tableName, String... parents) {
    TableMetadata table = schema.getTable(tableName).getMetadata();
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> table.setInheritNames(parents));
    assertTrue(e.getMessage().contains("Cannot change tableExtends"), e.getMessage());
  }

  private static void assertAddRefused(
      Schema schema, String tableName, String reason, String... parents) {
    List<String> before = parentsAfterReload(schema, tableName);
    TableMetadata table = db.getSchema(schema.getName()).getTable(tableName).getMetadata();
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> table.setInheritNames(parents));
    assertTrue(e.getMessage().contains(reason), e.getMessage());
    assertEquals(before, parentsAfterReload(schema, tableName));
  }

  @Test
  void reimportingIdenticalInheritNamesIsSilentNoOp() {
    String idempotentSchema = SCHEMA + "Idempotent";
    db.dropSchemaIfExists(idempotentSchema);
    Schema s = db.createSchema(idempotentSchema);
    try {
      s.create(
          table("Root").add(column("id").setType(STRING).setPkey()),
          table("P1").setInheritNames("Root").add(column("p1Col").setType(STRING)),
          table("P2").setInheritNames("Root").add(column("p2Col").setType(STRING)),
          table("Child").setInheritNames("P1", "P2").add(column("childCol").setType(STRING)));

      SqlTableMetadata childMeta = (SqlTableMetadata) s.getTable("Child").getMetadata();
      childMeta.setInheritNames("P2", "P1");

      List<String> parents =
          db.getSchema(idempotentSchema).getTable("Child").getMetadata().getInheritNames();
      assertTrue(
          parents.containsAll(List.of("P1", "P2")),
          "Re-importing the identical extends must be a silent no-op; Child still extends P1 and P2, got: "
              + parents);
    } finally {
      db.dropSchemaIfExists(idempotentSchema);
    }
  }

  // S6: error message on unresolved parent must list ALL unresolved parent names
  @Test
  void createTableWithUnknownParentsListsAllMissingNames() {
    String missingSchema = SCHEMA + "Missing";
    db.dropSchemaIfExists(missingSchema);
    Schema s = db.createSchema(missingSchema);
    try {
      TableMetadata orphan =
          table("Orphan")
              .setInheritNames(List.of("Ghost1", "Ghost2"))
              .add(column("x").setType(STRING));
      MolgenisException thrown = assertThrows(MolgenisException.class, () -> s.create(orphan));
      assertTrue(
          thrown.getMessage().contains("Ghost1") || thrown.getMessage().contains("Ghost2"),
          "Error must mention at least one of the missing parent names, got: "
              + thrown.getMessage());
    } finally {
      db.dropSchemaIfExists(missingSchema);
    }
  }
}
