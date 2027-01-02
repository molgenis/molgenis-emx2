package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.Constants.MG_ROLES;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.SqlQuery.COUNT_FIELD;
import static org.molgenis.emx2.sql.SqlQuery.EXISTS_FIELD;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.jooq.Record;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.*;

class TestRowLevelSecurity {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static Database database;
  private static final String SCHEMA = TestRowLevelSecurity.class.getSimpleName();
  private static final String ARTICLES = "Articles";

  private static final Username USER_TEAM_A = new Username("rls_user_team_a");
  private static final Username USER_TEAM_B = new Username("rls_user_team_b");
  private static final Username USER_VIEWER = new Username("rls_user_viewer");
  private static final Username USER_NO_ACCESS = new Username("rls_user_noaccess");
  private static final Username USER_COUNT = new Username("rls_user_count");
  private static final Username USER_EXISTS = new Username("rls_user_exists");

  @BeforeAll
  static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();

    for (Username user :
        List.of(USER_TEAM_A, USER_TEAM_B, USER_VIEWER, USER_NO_ACCESS, USER_COUNT, USER_EXISTS)) {
      if (!database.hasUser(user)) {
        database.addUser(user);
      }
    }

    Schema schema = database.dropCreateSchema(SCHEMA);
    schema.create(table(ARTICLES).add(column("id").setPkey()).add(column("title")));

    schema.createRole("TeamA");
    schema.createRole("TeamB");
    schema.grant(
        "TeamA",
        new TablePermission(ARTICLES)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));
    schema.grant(
        "TeamB",
        new TablePermission(ARTICLES)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));

    // Row visible only to TeamA
    schema
        .getTable(ARTICLES)
        .insert(
            new Row()
                .setString("id", "a1")
                .setString("title", "Team A only")
                .set(MG_ROLES, new String[] {"TeamA"}));
    // Row visible only to TeamB
    schema
        .getTable(ARTICLES)
        .insert(
            new Row()
                .setString("id", "b1")
                .setString("title", "Team B only")
                .set(MG_ROLES, new String[] {"TeamB"}));
    // Row with no mg_roles assigned (visible only to VIEWER and above, not to custom role users)
    schema
        .getTable(ARTICLES)
        .insert(new Row().setString("id", "open").setString("title", "Public"));

    schema.addMember(USER_TEAM_A, "TeamA");
    schema.addMember(USER_TEAM_B, "TeamB");
    schema.addMember(USER_VIEWER, Privileges.VIEWER.toString());
    schema.addMember(USER_COUNT, Privileges.COUNT.toString());
    schema.addMember(USER_EXISTS, Privileges.EXISTS.toString());
  }

  @Test
  void mgRolesColumnIsCreatedOnTable() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    assertNotNull(
        schema.getMetadata().getTableMetadata(ARTICLES).getColumn(MG_ROLES),
        "mg_roles column should exist after row-level grant");
  }

  @Test
  void addMemberRejectsInternalRlsRoleName() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    // the row-level grant on TeamA created the internal RLS_TeamA proxy role
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> schema.addMember(USER_NO_ACCESS, "RLS_TeamA"));
    assertTrue(e.getMessage().contains("internal"), e.getMessage());
  }

  @Test
  void createRoleRejectsReservedRlsPrefix() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> schema.createRole("RLS_Custom"));
    assertTrue(e.getMessage().contains("reserved"), e.getMessage());
  }

  @Test
  void isRowLevelReportedInPermissions() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    Role teamA = schema.getRoleInfo("TeamA");
    TablePermission perm =
        teamA.permissions().stream()
            .filter(p -> ARTICLES.equals(p.table()))
            .findFirst()
            .orElseThrow();
    assertEquals(Boolean.TRUE, perm.isRowLevel());
  }

  @Test
  void mgRolesRejectsMultipleRoles() {
    database.setActiveUser(USER_TEAM_A);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row = new Row().setString("id", "mg_multi").set(MG_ROLES, new String[] {"TeamA", "TeamB"});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.insert(row));
    assertTrue(e.getMessage().contains("single role"), e.getMessage());
    database.becomeAdmin();
  }

  @Test
  void mgRolesRejectsRoleNotHeldByUser() {
    database.setActiveUser(USER_TEAM_A);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row = new Row().setString("id", "mg_notheld").set(MG_ROLES, new String[] {"TeamB"});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.insert(row));
    assertTrue(e.getMessage().contains("must be Manager or hold the role"), e.getMessage());
    database.becomeAdmin();
  }

  @Test
  void mgRolesRejectsNonExistentRole() {
    database.setActiveUser(USER_TEAM_A);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row = new Row().setString("id", "mg_nosuch").set(MG_ROLES, new String[] {"NoSuchRole"});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.insert(row));
    assertTrue(e.getMessage().contains("is not a valid custom role"), e.getMessage());
    database.becomeAdmin();
  }

  @Test
  void mgRolesRejectsNonExistentRoleForAdmin() {
    database.becomeAdmin();
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row =
        new Row().setString("id", "mg_nosuch_admin").set(MG_ROLES, new String[] {"IkBestaNiet"});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.insert(row));
    assertTrue(e.getMessage().contains("is not a valid custom role"), e.getMessage());
  }

  @Test
  void mgRolesRejectsNonExistentRoleForManager() {
    database.becomeAdmin();
    Username managerUser = new Username("rls_user_manager_mgroles");
    if (!database.hasUser(managerUser)) {
      database.addUser(managerUser);
    }
    database.getSchema(SCHEMA).addMember(managerUser, Privileges.MANAGER.toString());

    database.setActiveUser(managerUser);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row =
        new Row().setString("id", "mg_nosuch_manager").set(MG_ROLES, new String[] {"IkBestaNiet"});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.insert(row));
    assertTrue(e.getMessage().contains("is not a valid custom role"), e.getMessage());
    database.becomeAdmin();
  }

  @Test
  void mgRolesRejectsNonExistentRoleOnUpdate() {
    database.becomeAdmin();
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    articles.insert(
        new Row().setString("id", "mg_nosuch_update").set(MG_ROLES, new String[] {"TeamA"}));

    Row update =
        new Row().setString("id", "mg_nosuch_update").set(MG_ROLES, new String[] {"IkBestaNiet"});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.update(update));
    assertTrue(e.getMessage().contains("is not a valid custom role"), e.getMessage());

    assertArrayEquals(
        new String[] {"TeamA"}, retrieveArticle("mg_nosuch_update").getStringArray(MG_ROLES));
    articles.delete(new Row().setString("id", "mg_nosuch_update"));
  }

  @Test
  void mgRolesAcceptsExistingRole() {
    database.becomeAdmin();
    Username managerUser = new Username("rls_user_manager_assigns");
    if (!database.hasUser(managerUser)) {
      database.addUser(managerUser);
    }
    database.getSchema(SCHEMA).addMember(managerUser, Privileges.MANAGER.toString());

    database.setActiveUser(managerUser);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    assertDoesNotThrow(
        () ->
            articles.insert(
                new Row()
                    .setString("id", "mg_manager_assign")
                    .set(MG_ROLES, new String[] {"TeamA"})));

    database.becomeAdmin();
    assertArrayEquals(
        new String[] {"TeamA"}, retrieveArticle("mg_manager_assign").getStringArray(MG_ROLES));
    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .delete(new Row().setString("id", "mg_manager_assign"));
  }

  @Test
  void mgRolesRejectsInternalRlsRoleName() {
    database.setActiveUser(USER_TEAM_A);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row = new Row().setString("id", "mg_internal").set(MG_ROLES, new String[] {"RLS_TeamA"});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.insert(row));
    assertTrue(e.getMessage().contains("internal"), e.getMessage());
    database.becomeAdmin();
  }

  @Test
  void mgRolesRejectsSystemRoleName() {
    database.setActiveUser(USER_TEAM_A);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row =
        new Row()
            .setString("id", "mg_system")
            .set(MG_ROLES, new String[] {Privileges.VIEWER.toString()});
    MolgenisException e = assertThrows(MolgenisException.class, () -> articles.insert(row));
    assertTrue(e.getMessage().contains("system role"), e.getMessage());
    database.becomeAdmin();
  }

  @Test
  void deleteRoleRejectsInternalRlsRoleName() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> schema.deleteRole("RLS_TeamA"));
    assertTrue(e.getMessage().contains("internal"), e.getMessage());
    assertTrue(schema.getRoles().contains("TeamA"), "TeamA must survive");
  }

  @Test
  void deleteRowLevelRoleInSchemaWithSubclassTable() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA + "Inherit");
    schema.create(
        table("Patient").add(column("id").setPkey()).add(column("name")),
        table("InPatient").setInheritName("Patient").add(column("ward")));
    schema.createRole("PatientViewer");
    schema.grant("PatientViewer", new TablePermission("Patient").select(true).rowLevel(true));

    database.tx(db -> db.getSchema(schema.getName()).deleteRole("PatientViewer"));

    assertFalse(database.getSchema(schema.getName()).getRoles().contains("PatientViewer"));
  }

  @Test
  void deleteRoleRejectsMgRolesReferenceFromSubclassRow() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA + "InheritRef");
    schema.create(
        table("Patient").add(column("id").setPkey()).add(column("name")),
        table("InPatient").setInheritName("Patient").add(column("ward")));
    schema.createRole("PatientViewer");
    schema.grant("PatientViewer", new TablePermission("Patient").select(true).rowLevel(true));
    schema
        .getTable("InPatient")
        .insert(new Row().setString("id", "p1").set(MG_ROLES, new String[] {"PatientViewer"}));

    MolgenisException e =
        assertThrows(MolgenisException.class, () -> schema.deleteRole("PatientViewer"));
    assertTrue(e.getMessage().contains("still reference it in mg_roles"), e.getMessage());
  }

  @Test
  void grantRejectsInternalRlsRoleName() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    TablePermission permission = new TablePermission(ARTICLES).select(true);
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> schema.grant("RLS_TeamA", permission));
    assertTrue(e.getMessage().contains("internal"), e.getMessage());
  }

  @Test
  void revokeRejectsInternalRlsRoleName() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> schema.revoke("RLS_TeamA", ARTICLES));
    assertTrue(e.getMessage().contains("internal"), e.getMessage());
  }

  @Test
  void getRoleInfoRejectsInternalRlsRoleName() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    MolgenisException e =
        assertThrows(MolgenisException.class, () -> schema.getRoleInfo("RLS_TeamA"));
    assertTrue(e.getMessage().contains("internal"), e.getMessage());
  }

  @Test
  void schemaRolesExcludeInternalRlsRoles() {
    database.becomeAdmin();
    List<String> roles = database.getSchema(SCHEMA).getRoles();
    assertTrue(roles.contains("TeamA"), roles.toString());
    assertTrue(roles.stream().noneMatch(r -> r.startsWith("RLS_")), roles.toString());
  }

  @Test
  void inheritedRolesForActiveUserExcludeInternalRlsRoles() {
    database.setActiveUser(USER_TEAM_A);
    List<String> roles = database.getSchema(SCHEMA).getInheritedRolesForActiveUser();
    assertTrue(roles.contains("TeamA"), roles.toString());
    assertTrue(roles.stream().noneMatch(r -> r.startsWith("RLS_")), roles.toString());
    database.becomeAdmin();
  }

  @Test
  void adminInheritedRolesExcludeInternalRlsRoles() {
    database.becomeAdmin();
    List<String> roles = database.getSchema(SCHEMA).getInheritedRolesForActiveUser();
    assertTrue(roles.stream().noneMatch(r -> r.startsWith("RLS_")), roles.toString());
  }

  @Test
  void mgRolesEmptyArrayIsAllowedLikeNull() {
    database.becomeAdmin();
    Username editorUser = new Username("rls_user_editor_mgroles");
    if (!database.hasUser(editorUser)) {
      database.addUser(editorUser);
    }
    database.getSchema(SCHEMA).addMember(editorUser, Privileges.EDITOR.toString());

    database.setActiveUser(editorUser);
    Table articles = database.getSchema(SCHEMA).getTable(ARTICLES);
    Row row = new Row().setString("id", "mg_empty").set(MG_ROLES, new String[] {});
    assertDoesNotThrow(() -> articles.insert(row));

    database.becomeAdmin();
    database.getSchema(SCHEMA).getTable(ARTICLES).delete(new Row().setString("id", "mg_empty"));
  }

  @Test
  void mgRolesDefaultsToOwnRoleOnInsertWhenOmitted() {
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(ARTICLES)
                .insert(
                    new Row().setString("id", "mg_default").setString("title", "No role given")));

    database.becomeAdmin();
    assertArrayEquals(
        new String[] {"TeamA"},
        retrieveArticle("mg_default").getStringArray(MG_ROLES),
        "row should be owned by the role that inserted it");

    database.getSchema(SCHEMA).getTable(ARTICLES).delete(new Row().setString("id", "mg_default"));
  }

  @Test
  void mgRolesDefaultsToOwnRoleOnSaveWhenEmptyArrayGiven() {
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(ARTICLES)
                .save(
                    new Row()
                        .setString("id", "mg_default_save")
                        .setString("title", "Empty roles given")
                        .set(MG_ROLES, new String[] {})));

    database.becomeAdmin();
    assertArrayEquals(
        new String[] {"TeamA"}, retrieveArticle("mg_default_save").getStringArray(MG_ROLES));

    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .delete(new Row().setString("id", "mg_default_save"));
  }

  @Test
  void mgRolesDefaultIsVisibleToOwnRoleOnly() {
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db -> {
          Table articles = db.getSchema(SCHEMA).getTable(ARTICLES);
          articles.insert(new Row().setString("id", "mg_default_visible"));
          assertTrue(
              articles.retrieveRows().stream()
                  .anyMatch(r -> "mg_default_visible".equals(r.getString("id"))),
              "inserter should see its own row");
        });

    database.setActiveUser(USER_TEAM_B);
    database.tx(
        db ->
            assertFalse(
                db.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows().stream()
                    .anyMatch(r -> "mg_default_visible".equals(r.getString("id"))),
                "other role should not see the row"));

    database.becomeAdmin();
    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .delete(new Row().setString("id", "mg_default_visible"));
  }

  @Test
  void mgRolesIsNotDefaultedForUsersWithUnrestrictedAccess() {
    database.becomeAdmin();
    Username editorUser = new Username("rls_user_editor_default");
    if (!database.hasUser(editorUser)) {
      database.addUser(editorUser);
    }
    database.getSchema(SCHEMA).addMember(editorUser, Privileges.EDITOR.toString());

    database.setActiveUser(editorUser);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(ARTICLES)
                .insert(new Row().setString("id", "mg_editor").setString("title", "Editor row")));

    database.becomeAdmin();
    assertNull(
        retrieveArticle("mg_editor").getStringArray(MG_ROLES),
        "editors write unowned rows, as before");

    database.getSchema(SCHEMA).getTable(ARTICLES).delete(new Row().setString("id", "mg_editor"));
  }

  @Test
  void mgRolesOfExistingRowIsNotChangedByUpdate() {
    database.becomeAdmin();
    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .insert(
            new Row()
                .setString("id", "mg_update")
                .setString("title", "before")
                .set(MG_ROLES, new String[] {"TeamA"}));

    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(ARTICLES)
                .update(new Row().setString("id", "mg_update").setString("title", "after")));

    database.becomeAdmin();
    Row updated = retrieveArticle("mg_update");
    assertEquals("after", updated.getString("title"));
    assertArrayEquals(new String[] {"TeamA"}, updated.getStringArray(MG_ROLES));

    database.getSchema(SCHEMA).getTable(ARTICLES).delete(new Row().setString("id", "mg_update"));
  }

  @Test
  void mgRolesOfExistingRowIsKeptWhenOwnerSavesWithoutRoles() {
    database.becomeAdmin();
    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .insert(
            new Row()
                .setString("id", "mg_save_existing")
                .setString("title", "before")
                .set(MG_ROLES, new String[] {"TeamA"}));

    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(ARTICLES)
                .save(new Row().setString("id", "mg_save_existing").setString("title", "after")));

    database.becomeAdmin();
    Row saved = retrieveArticle("mg_save_existing");
    assertEquals("after", saved.getString("title"));
    assertArrayEquals(new String[] {"TeamA"}, saved.getStringArray(MG_ROLES));

    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .delete(new Row().setString("id", "mg_save_existing"));
  }

  @Test
  void mgRolesOfExistingRowCannotBeTakenOverBySaveFromOtherRole() {
    database.becomeAdmin();
    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .insert(
            new Row()
                .setString("id", "mg_save_foreign")
                .setString("title", "before")
                .set(MG_ROLES, new String[] {"TeamA"}));

    // the omitted owner is defaulted to TeamB, after which the row-level policy rejects the write
    database.setActiveUser(USER_TEAM_B);
    SqlMolgenisException e =
        assertThrows(
            SqlMolgenisException.class,
            () ->
                database.tx(
                    db ->
                        db.getSchema(SCHEMA)
                            .getTable(ARTICLES)
                            .save(
                                new Row()
                                    .setString("id", "mg_save_foreign")
                                    .setString("title", "hijacked"))));
    assertTrue(e.getMessage().contains("row-level security policy"), e.getMessage());

    database.becomeAdmin();
    Row untouched = retrieveArticle("mg_save_foreign");
    assertEquals("before", untouched.getString("title"));
    assertArrayEquals(new String[] {"TeamA"}, untouched.getStringArray(MG_ROLES));

    database
        .getSchema(SCHEMA)
        .getTable(ARTICLES)
        .delete(new Row().setString("id", "mg_save_foreign"));
  }

  private static Row retrieveArticle(String id) {
    return database.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows().stream()
        .filter(r -> id.equals(r.getString("id")))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void teamAUserSeesOnlyTeamARows() {
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db -> {
          List<Row> rows = db.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows();
          List<String> ids = rows.stream().map(r -> r.getString("id")).toList();
          assertTrue(ids.contains("a1"), "should see TeamA row");
          assertFalse(ids.contains("open"), "should NOT see row with no mg_roles assigned");
          assertFalse(ids.contains("b1"), "should NOT see TeamB-only row");
        });
  }

  @Test
  void teamBUserSeesOnlyTeamBRows() {
    database.setActiveUser(USER_TEAM_B);
    database.tx(
        db -> {
          List<Row> rows = db.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows();
          List<String> ids = rows.stream().map(r -> r.getString("id")).toList();
          assertTrue(ids.contains("b1"), "should see TeamB row");
          assertFalse(ids.contains("open"), "should NOT see row with no mg_roles assigned");
          assertFalse(ids.contains("a1"), "should NOT see TeamA-only row");
        });
  }

  @Test
  void userWithNoGrantCannotSelectTable() {
    database.setActiveUser(USER_NO_ACCESS);
    database.tx(
        db ->
            assertThrows(
                Exception.class, () -> db.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows()));
  }

  @Test
  void adminSeesAllRows() {
    database.becomeAdmin();
    List<Row> rows = database.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows();
    assertEquals(3, rows.size());
  }

  @Test
  void grantingRowLevelTwiceIsIdempotent() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    assertDoesNotThrow(
        () -> schema.grant("TeamA", new TablePermission(ARTICLES).select(true).rowLevel(true)));
  }

  @Test
  void teamAUserCanInsertRowVisibleToOwnTeam() {
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db -> {
          db.getSchema(SCHEMA)
              .getTable(ARTICLES)
              .insert(
                  new Row()
                      .setString("id", "a2")
                      .setString("title", "Inserted by TeamA")
                      .set(MG_ROLES, new String[] {"TeamA"}));
          List<Row> rows = db.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows();
          assertTrue(rows.stream().anyMatch(r -> "a2".equals(r.getString("id"))));
        });

    // Cleanup
    database.becomeAdmin();
    database.getSchema(SCHEMA).getTable(ARTICLES).delete(new Row().setString("id", "a2"));
  }

  @Test
  void teamAUserCannotUpdateTeamBRow() {
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(ARTICLES)
                .update(new Row().setString("id", "b1").setString("title", "hacked")));

    database.becomeAdmin();
    Row b1 =
        database.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows().stream()
            .filter(r -> "b1".equals(r.getString("id")))
            .findFirst()
            .orElseThrow();
    assertEquals("Team B only", b1.getString("title"), "TeamB row should be unchanged");
  }

  @Test
  void teamAUserCannotDeleteTeamBRow() {
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db -> db.getSchema(SCHEMA).getTable(ARTICLES).delete(new Row().setString("id", "b1")));

    database.becomeAdmin();
    boolean b1StillExists =
        database.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows().stream()
            .anyMatch(r -> "b1".equals(r.getString("id")));
    assertTrue(b1StillExists, "TeamB row should still exist after TeamA delete attempt");
  }

  @Test
  void revokingLastRowLevelGrantDisablesRls() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    schema.createRole("TempRole");
    schema.grant("TempRole", new TablePermission(ARTICLES).select(true).rowLevel(true));

    assertTrue(
        schema.getRoleInfo("TempRole").permissions().stream()
            .anyMatch(p -> ARTICLES.equals(p.table()) && p.hasRowLevel()));

    schema.revoke("TempRole", ARTICLES);
    schema.deleteRole("TempRole");

    assertTrue(
        schema.getRoleInfo("TeamA").permissions().stream()
            .anyMatch(p -> ARTICLES.equals(p.table()) && p.hasRowLevel()));
  }

  @Test
  void viewerPlusCustomRoleSeesAllRowsButCanOnlyMutateOwned() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    String table = "WriteOnlyTable";
    Username user = new Username("rls_user_write_only");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }

    schema.create(table(table).add(column("id").setPkey()).add(column("title")));
    schema.createRole("WriteOnlyRole");
    schema.grant(
        "WriteOnlyRole",
        new TablePermission(table)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));
    // Assigning VIEWER gives the user visibility of all rows; the custom role restricts DML to
    // owned rows only.
    schema.addMember(user, "WriteOnlyRole");
    schema.addMember(user, Privileges.VIEWER.toString());

    // Admin inserts rows owned by different roles
    schema
        .getTable(table)
        .insert(
            new Row()
                .setString("id", "wo1")
                .setString("title", "owned")
                .set(MG_ROLES, new String[] {"WriteOnlyRole"}));
    schema
        .getTable(table)
        .insert(new Row().setString("id", "wo2").setString("title", "other role's row"));

    // User should see ALL rows (VIEWER bypass in SELECT policy)
    database.setActiveUser(user);
    database.tx(
        db -> {
          List<Row> rows = db.getSchema(SCHEMA).getTable(table).retrieveRows();
          List<String> ids = rows.stream().map(r -> r.getString("id")).toList();
          assertTrue(ids.contains("wo1"), "should see own row");
          assertTrue(ids.contains("wo2"), "should see row owned by no-one");
        });

    // User can update their own row
    database.setActiveUser(user);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(table)
                .update(new Row().setString("id", "wo1").setString("title", "updated")));
    database.becomeAdmin();
    Row wo1 =
        database.getSchema(SCHEMA).getTable(table).retrieveRows().stream()
            .filter(r -> "wo1".equals(r.getString("id")))
            .findFirst()
            .orElseThrow();
    assertEquals("updated", wo1.getString("title"), "own row should be updated");

    // User cannot update a row they don't own (DML policy: no EDITOR, no mg_roles match)
    database.setActiveUser(user);
    database.tx(
        db ->
            db.getSchema(SCHEMA)
                .getTable(table)
                .update(new Row().setString("id", "wo2").setString("title", "hacked")));
    database.becomeAdmin();
    Row wo2 =
        database.getSchema(SCHEMA).getTable(table).retrieveRows().stream()
            .filter(r -> "wo2".equals(r.getString("id")))
            .findFirst()
            .orElseThrow();
    assertEquals("other role's row", wo2.getString("title"), "unowned row should be unchanged");

    // Cleanup
    database.becomeAdmin();
    schema.getTable(table).delete(new Row().setString("id", "wo1"));
    schema.revoke("WriteOnlyRole", table);
    schema.deleteRole("WriteOnlyRole");
  }

  @Test
  void rlsIsDisabledWhenAllRowLevelGrantsAreRevoked() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    String table = "Solo";
    schema.create(table(table).add(column("id").setPkey()));
    schema.createRole("SoloRole");
    schema.grant("SoloRole", new TablePermission(table).select(true).rowLevel(true));

    assertTrue(
        schema.getRoleInfo("SoloRole").permissions().stream()
            .anyMatch(p -> table.equals(p.table()) && p.hasRowLevel()));

    schema.revoke("SoloRole", table);

    assertTrue(
        schema.getRoleInfo("SoloRole").permissions().stream()
            .noneMatch(p -> table.equals(p.table())));

    schema.deleteRole("SoloRole");
  }

  @Test
  void nonRlsRoleSeesAllRowsWhenAnotherRoleEnablesRls() {
    // Regression: granting RLS to one role must not restrict another role that has a plain
    // (non-RLS) grant on the same table.
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    String table = "MixedAccessTable";
    Username rlsUser = new Username("rls_user_mixed_rls");
    Username plainUser = new Username("rls_user_mixed_plain");
    for (Username u : List.of(rlsUser, plainUser)) {
      if (!database.hasUser(u)) {
        database.addUser(u);
      }
    }

    schema.create(table(table).add(column("id").setPkey()).add(column("title")));
    schema.createRole("MixedRlsRole");
    schema.createRole("MixedPlainRole");

    // Plain (non-RLS) grant first
    schema.grant("MixedPlainRole", new TablePermission(table).select(true).insert(true));
    // RLS grant second — this is what used to break the plain grant
    schema.grant(
        "MixedRlsRole", new TablePermission(table).select(true).insert(true).rowLevel(true));

    schema
        .getTable(table)
        .insert(
            new Row()
                .setString("id", "m1")
                .setString("title", "rls row")
                .set(MG_ROLES, new String[] {"MixedRlsRole"}));
    schema.getTable(table).insert(new Row().setString("id", "m2").setString("title", "plain row"));

    schema.addMember(rlsUser, "MixedRlsRole");
    schema.addMember(plainUser, "MixedPlainRole");

    // RLS user sees only their row
    database.setActiveUser(rlsUser);
    database.tx(
        db -> {
          List<Row> rows = db.getSchema(SCHEMA).getTable(table).retrieveRows();
          List<String> ids = rows.stream().map(r -> r.getString("id")).toList();
          assertTrue(ids.contains("m1"), "RLS user should see their row");
          assertFalse(ids.contains("m2"), "RLS user should NOT see unowned row");
        });

    // Plain user sees ALL rows — the RLS grant for MixedRlsRole must not restrict MixedPlainRole
    database.setActiveUser(plainUser);
    database.tx(
        db -> {
          List<Row> rows = db.getSchema(SCHEMA).getTable(table).retrieveRows();
          List<String> ids = rows.stream().map(r -> r.getString("id")).toList();
          assertTrue(ids.contains("m1"), "plain user should see RLS row");
          assertTrue(ids.contains("m2"), "plain user should see plain row");
        });

    // Cleanup
    database.becomeAdmin();
    schema.getTable(table).delete(new Row().setString("id", "m1"));
    schema.revoke("MixedRlsRole", table);
    schema.revoke("MixedPlainRole", table);
    schema.deleteRole("MixedRlsRole");
    schema.deleteRole("MixedPlainRole");
  }

  @Test
  void switchingGrantToRowLevelEnforcesRlsForThatRole() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    String table = "FlipOnTable";
    String role = "FlipOnRole";
    Username user = new Username("rls_user_flip_on");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }

    schema.create(table(table).add(column("id").setPkey()).add(column("title")));
    schema.createRole(role);
    schema.grant(
        role, new TablePermission(table).select(true).insert(true).update(true).delete(true));
    schema.grant(
        role,
        new TablePermission(table)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));

    schema
        .getTable(table)
        .insert(
            new Row()
                .setString("id", "f1")
                .setString("title", "owned")
                .set(MG_ROLES, new String[] {role}));
    schema.getTable(table).insert(new Row().setString("id", "f2").setString("title", "unowned"));
    schema.addMember(user, role);

    assertTrue(
        schema.getRoleInfo(role).permissions().stream()
            .anyMatch(p -> table.equals(p.table()) && p.hasRowLevel()),
        "permission should report row level after the switch");

    database.setActiveUser(user);
    database.tx(
        db -> {
          List<String> ids =
              db.getSchema(SCHEMA).getTable(table).retrieveRows().stream()
                  .map(r -> r.getString("id"))
                  .toList();
          assertTrue(ids.contains("f1"), "should see own row");
          assertFalse(
              ids.contains("f2"), "should NOT see unowned row after switching to row level");
        });

    // Cleanup
    database.becomeAdmin();
    schema.getTable(table).delete(new Row().setString("id", "f1"));
    schema.removeMember(user);
    schema.revoke(role, table);
    schema.deleteRole(role);
  }

  @Test
  void switchingGrantOffRowLevelRestoresFullTableAccess() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    String table = "FlipOffTable";
    String role = "FlipOffRole";
    Username user = new Username("rls_user_flip_off");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }

    schema.create(table(table).add(column("id").setPkey()).add(column("title")));
    schema.createRole(role);
    schema.grant(
        role,
        new TablePermission(table)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));

    schema
        .getTable(table)
        .insert(
            new Row()
                .setString("id", "g1")
                .setString("title", "owned")
                .set(MG_ROLES, new String[] {role}));
    schema.getTable(table).insert(new Row().setString("id", "g2").setString("title", "unowned"));
    schema.addMember(user, role);

    database.setActiveUser(user);
    database.tx(
        db ->
            assertFalse(
                db.getSchema(SCHEMA).getTable(table).retrieveRows().stream()
                    .anyMatch(r -> "g2".equals(r.getString("id"))),
                "unowned row should be hidden while row level is on"));

    database.becomeAdmin();
    schema.grant(
        role,
        new TablePermission(table)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(false));

    assertTrue(
        schema.getRoleInfo(role).permissions().stream()
            .noneMatch(p -> table.equals(p.table()) && p.hasRowLevel()),
        "permission should no longer report row level");
    assertFalse(
        rowLevelSecurityEnabled(table),
        "row level security should be disabled once the last row level grant is gone");

    database.setActiveUser(user);
    database.tx(
        db -> {
          List<String> ids =
              db.getSchema(SCHEMA).getTable(table).retrieveRows().stream()
                  .map(r -> r.getString("id"))
                  .toList();
          assertTrue(ids.contains("g1"), "should see own row");
          assertTrue(ids.contains("g2"), "should see unowned row after switching row level off");
        });
  }

  @Test
  void omittedIsRowLevelKeepsTheExistingMode() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    String table = "KeepModeTable";
    String role = "KeepModeRole";
    Username user = new Username("rls_user_keep_mode");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }

    schema.create(table(table).add(column("id").setPkey()).add(column("title")));
    schema.createRole(role);
    schema.grant(role, new TablePermission(table).select(true).rowLevel(true));
    // isRowLevel not specified: this only adds insert, it must not downgrade to a plain grant
    schema.grant(role, new TablePermission(table).insert(true));

    schema
        .getTable(table)
        .insert(
            new Row()
                .setString("id", "k1")
                .setString("title", "owned")
                .set(MG_ROLES, new String[] {role}));
    schema.getTable(table).insert(new Row().setString("id", "k2").setString("title", "unowned"));
    schema.addMember(user, role);

    assertTrue(
        schema.getRoleInfo(role).permissions().stream()
            .anyMatch(p -> table.equals(p.table()) && p.hasRowLevel()),
        "row level should be preserved when isRowLevel is not specified");

    database.setActiveUser(user);
    database.tx(
        db -> {
          List<String> ids =
              db.getSchema(SCHEMA).getTable(table).retrieveRows().stream()
                  .map(r -> r.getString("id"))
                  .toList();
          assertTrue(ids.contains("k1"), "should see own row");
          assertFalse(ids.contains("k2"), "should NOT see unowned row");
        });

    database.becomeAdmin();
    schema.getTable(table).delete(new Row().setString("id", "k1"));
    schema.removeMember(user);
    schema.revoke(role, table);
    schema.deleteRole(role);
  }

  private static boolean rowLevelSecurityEnabled(String tableName) {
    Record record =
        ((SqlDatabase) database)
            .getJooq()
            .fetchOne(
                "select relrowsecurity as rls from pg_class where oid = cast(? as regclass)",
                "\"" + SCHEMA + "\".\"" + tableName + "\"");
    return Boolean.TRUE.equals(record.get("rls", Boolean.class));
  }

  @Test
  void tablePermissionsReportsIsRowLevelTrueForUserWithViewerAndRlsRole() {
    database.becomeAdmin();
    Schema schema = database.getSchema(SCHEMA);
    Username user = new Username("rls_user_viewer_and_rls");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    schema.addMember(user, "TeamA");
    schema.addMember(user, Privileges.VIEWER.toString());

    database.setActiveUser(user);
    database.tx(
        db -> {
          List<TablePermission> perms = db.getSchema(SCHEMA).getPermissionsForActiveUser();
          TablePermission articlesPerm =
              perms.stream()
                  .filter(p -> ARTICLES.equals(p.table()))
                  .findFirst()
                  .orElseThrow(() -> new AssertionError("No permission found for " + ARTICLES));
          assertEquals(
              Boolean.TRUE,
              articlesPerm.isRowLevel(),
              "isRowLevel should be true for a user whose access comes from an RLS role");
        });

    database.becomeAdmin();
    schema.removeMember(user);
  }

  @Test
  void viewerSeesAllRowsDespiteRls() {
    database.setActiveUser(USER_VIEWER);
    database.tx(
        db -> {
          List<Row> rows = db.getSchema(SCHEMA).getTable(ARTICLES).retrieveRows();
          List<String> ids = rows.stream().map(r -> r.getString("id")).toList();
          assertTrue(ids.contains("a1"), "Viewer should see TeamA row");
          assertTrue(ids.contains("b1"), "Viewer should see TeamB row");
          assertTrue(ids.contains("open"), "Viewer should see public row");
        });
  }

  @Test
  void countRoleCountsAllRowsDespiteRls() {
    database.setActiveUser(USER_COUNT);
    database.tx(
        db -> {
          Schema schema = db.getSchema(SCHEMA);
          assertThrows(
              MolgenisException.class,
              () -> schema.getTable(ARTICLES).retrieveRows(),
              "Count role must not be able to read rows");
          assertEquals(
              3,
              aggregateCount(schema),
              "Count role should count every row, row level security must not filter aggregates");
        });
  }

  @Test
  void existsRoleSeesDataDespiteRls() {
    database.setActiveUser(USER_EXISTS);
    database.tx(
        db -> {
          String json =
              db.getSchema(SCHEMA).query(ARTICLES + "_agg", s(EXISTS_FIELD)).retrieveJSON();
          assertTrue(readAgg(json).get(EXISTS_FIELD).asBoolean(), "Exists role should see data");
        });
  }

  @Test
  void customRoleAggregateStaysLimitedToOwnRows() {
    // the select bypass keys on the 'Exists' system role; a custom (row level) role only holds
    // 'Member', so its aggregates stay filtered by the row policies
    database.setActiveUser(USER_TEAM_A);
    database.tx(
        db ->
            assertEquals(
                1,
                aggregateCount(db.getSchema(SCHEMA)),
                "TeamA should only count the rows it is allowed to see"));
  }

  private static int aggregateCount(Schema schema) {
    return readAgg(schema.query(ARTICLES + "_agg", s(COUNT_FIELD)).retrieveJSON())
        .get(COUNT_FIELD)
        .asInt();
  }

  private static com.fasterxml.jackson.databind.JsonNode readAgg(String json) {
    try {
      return MAPPER.readTree(json).get(ARTICLES + "_agg");
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("could not parse aggregate response: " + json, e);
    }
  }

  @Test
  void grantOnInheritedTableIsRejected() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema("TestRlsInheritReject");
    schema.create(table("Root").add(column("id").setPkey()));
    schema.create(table("Sub").setInheritName("Root"));
    schema.createRole("RejectRole");

    TablePermission subPermission = new TablePermission("Sub").select(true);
    MolgenisException ex =
        assertThrows(MolgenisException.class, () -> schema.grant("RejectRole", subPermission));
    assertTrue(
        ex.getMessage().contains("inherited table"),
        "error should mention that the table is inherited: " + ex.getMessage());

    // Same restriction applies to row-level grants.
    TablePermission rowLevelSubPermission = new TablePermission("Sub").select(true).rowLevel(true);
    assertThrows(MolgenisException.class, () -> schema.grant("RejectRole", rowLevelSubPermission));
  }

  @Test
  void rlsGrantOnRootCrudWorksOnSubclassAcrossInheritanceTree() {
    database.becomeAdmin();
    String root = "InheritParent";
    String child = "InheritChild";
    String roleA = "InheritTeamA";
    String roleB = "InheritTeamB";
    Username userA = new Username("rls_inherit_a");
    Username userB = new Username("rls_inherit_b");
    Schema schema = database.dropCreateSchema("TestRlsInheritSubclass");
    for (Username u : List.of(userA, userB)) {
      if (!database.hasUser(u)) {
        database.addUser(u);
      }
    }

    schema.create(table(root).add(column("id").setPkey()).add(column("title")));
    schema.create(table(child).setInheritName(root).add(column("childField")));

    schema.createRole(roleA);
    schema.createRole(roleB);
    // RLS grant on root propagates to every descendant in the tree.
    schema.grant(
        roleA,
        new TablePermission(root)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));
    schema.grant(roleB, new TablePermission(root).select(true).rowLevel(true));

    schema.addMember(userA, roleA);
    schema.addMember(userB, roleB);

    // INSERT on subclass via TeamA
    database.setActiveUser(userA);
    database.tx(
        db ->
            db.getSchema(schema.getName())
                .getTable(child)
                .insert(
                    new Row()
                        .setString("id", "c1")
                        .setString("title", "team a child")
                        .setString("childField", "x")
                        .set(MG_ROLES, new String[] {roleA})));

    // SELECT on subclass: TeamA sees their row
    database.setActiveUser(userA);
    database.tx(
        db -> {
          List<String> ids =
              db.getSchema(schema.getName()).getTable(child).retrieveRows().stream()
                  .map(r -> r.getString("id"))
                  .toList();
          assertTrue(ids.contains("c1"), "TeamA should see their inserted row on the subclass");
        });

    // SELECT on root: TeamA can see the row through the root table too
    database.setActiveUser(userA);
    database.tx(
        db -> {
          List<String> ids =
              db.getSchema(schema.getName()).getTable(root).retrieveRows().stream()
                  .map(r -> r.getString("id"))
                  .toList();
          assertTrue(ids.contains("c1"), "TeamA should see the row when querying root");
        });

    // TeamB has no insert grant: should not see TeamA's row
    database.setActiveUser(userB);
    database.tx(
        db -> {
          List<String> ids =
              db.getSchema(schema.getName()).getTable(child).retrieveRows().stream()
                  .map(r -> r.getString("id"))
                  .toList();
          assertFalse(ids.contains("c1"), "TeamB should NOT see TeamA's row");
        });

    // UPDATE through subclass
    database.setActiveUser(userA);
    database.tx(
        db ->
            db.getSchema(schema.getName())
                .getTable(child)
                .update(new Row().setString("id", "c1").setString("title", "updated")));
    database.becomeAdmin();
    Row updated =
        database.getSchema(schema.getName()).getTable(child).retrieveRows().stream()
            .filter(r -> "c1".equals(r.getString("id")))
            .findFirst()
            .orElseThrow();
    assertEquals("updated", updated.getString("title"));

    // DELETE through subclass
    database.setActiveUser(userA);
    database.tx(
        db ->
            db.getSchema(schema.getName()).getTable(child).delete(new Row().setString("id", "c1")));
    database.becomeAdmin();
    assertTrue(
        database.getSchema(schema.getName()).getTable(child).retrieveRows().isEmpty(),
        "subclass row should be deleted");
    assertTrue(
        database.getSchema(schema.getName()).getTable(root).retrieveRows().isEmpty(),
        "root row should be deleted by cascade");
  }

  @Test
  void rlsGrantOnRootAllowsAccessIntoSubclasses() {
    database.becomeAdmin();
    String root = "RootParent";
    String child = "RootChild";
    String roleC = "InheritTeamC";
    Username userC = new Username("rls_inherit_c");
    Schema schema = database.dropCreateSchema("TestRlsInheritRoot");
    if (!database.hasUser(userC)) {
      database.addUser(userC);
    }

    schema.create(table(root).add(column("id").setPkey()).add(column("title")));
    schema.create(table(child).setInheritName(root).add(column("childField")));

    schema.createRole(roleC);
    // grant on root — must also propagate down so the root-side LEFT JOIN
    // to subclasses can read them.
    schema.grant(
        roleC,
        new TablePermission(root)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));
    schema.addMember(userC, roleC);

    // Insert via subclass as TeamC: root insert must satisfy root's RLS
    database.setActiveUser(userC);
    database.tx(
        db ->
            db.getSchema(schema.getName())
                .getTable(child)
                .insert(
                    new Row()
                        .setString("id", "k1")
                        .setString("title", "via subclass")
                        .setString("childField", "y")
                        .set(MG_ROLES, new String[] {roleC})));

    // SELECT on root joins all subclasses (LEFT JOIN); user must have grant on subclasses
    database.setActiveUser(userC);
    database.tx(
        db -> {
          List<Row> rows = db.getSchema(schema.getName()).getTable(root).retrieveRows();
          assertTrue(rows.stream().anyMatch(r -> "k1".equals(r.getString("id"))));
        });
  }

  @Test
  void rowLevelGrantOnRootAppliesToWritesThroughSubclass() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema("TestRlsInheritWrites");
    schema.create(table("Sample").add(column("id").setPkey()));
    schema.create(table("Biopsy").setInheritName("Sample").add(column("depth")));
    for (String role : List.of("TeamA", "TeamB")) {
      schema.createRole(role);
      schema.grant(
          role,
          new TablePermission("Sample").select(true).update(true).delete(true).rowLevel(true));
    }
    schema.addMember(USER_TEAM_A, "TeamA");
    schema
        .getTable("Biopsy")
        .insert(
            new Row().set("id", "a1").set("depth", "10").set(MG_ROLES, new String[] {"TeamA"}),
            new Row().set("id", "a2").set("depth", "10").set(MG_ROLES, new String[] {"TeamA"}),
            new Row().set("id", "b1").set("depth", "20").set(MG_ROLES, new String[] {"TeamB"}));

    database.setActiveUser(USER_TEAM_A);
    try {
      Table biopsy = database.getSchema(schema.getName()).getTable("Biopsy");
      biopsy.update(
          new Row().set("id", "a1").set("depth", "11"),
          new Row().set("id", "b1").set("depth", "99"));
      biopsy.delete(new Row().set("id", "a2"), new Row().set("id", "b1"));
    } finally {
      database.becomeAdmin();
    }

    assertEquals(
        List.of("a1 11", "b1 20"),
        database.getSchema(schema.getName()).getTable("Biopsy").retrieveRows().stream()
            .map(row -> row.getString("id") + " " + row.getString("depth"))
            .sorted()
            .toList());
  }

  @Test
  void rlsGrantPropagatesAcrossMultiLevelChain() {
    database.becomeAdmin();
    String grand = "Grand";
    String mid = "Mid";
    String leaf = "Leaf";
    String roleD = "InheritTeamD";
    Username userD = new Username("rls_inherit_d");
    Schema schema = database.dropCreateSchema("TestRlsInheritMulti");
    if (!database.hasUser(userD)) {
      database.addUser(userD);
    }

    schema.create(table(grand).add(column("id").setPkey()).add(column("title")));
    schema.create(table(mid).setInheritName(grand).add(column("midField")));
    schema.create(table(leaf).setInheritName(mid).add(column("leafField")));

    schema.createRole(roleD);
    // Grant on the root only
    schema.grant(
        roleD,
        new TablePermission(grand)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));
    schema.addMember(userD, roleD);

    // Insert on the leaf — three physical inserts must each satisfy RLS on
    // grand, mid, and leaf.
    database.setActiveUser(userD);
    database.tx(
        db ->
            db.getSchema(schema.getName())
                .getTable(leaf)
                .insert(
                    new Row()
                        .setString("id", "l1")
                        .setString("title", "deep")
                        .setString("midField", "m")
                        .setString("leafField", "l")
                        .set(MG_ROLES, new String[] {roleD})));

    database.setActiveUser(userD);
    database.tx(
        db -> {
          assertEquals(1, db.getSchema(schema.getName()).getTable(leaf).retrieveRows().size());
          assertEquals(1, db.getSchema(schema.getName()).getTable(mid).retrieveRows().size());
          assertEquals(1, db.getSchema(schema.getName()).getTable(grand).retrieveRows().size());
        });
  }

  @Test
  void deleteRoleFailsWhenRowsStillReferenceItInMgRoles() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema("TestRlsDeleteRoleBlocked");
    schema.create(table("Items").add(column("id").setPkey()).add(column("title")));
    schema.createRole("BlockedRole");
    schema.grant("BlockedRole", new TablePermission("Items").select(true).rowLevel(true));

    schema
        .getTable("Items")
        .insert(
            new Row()
                .setString("id", "i1")
                .setString("title", "owned")
                .set(MG_ROLES, new String[] {"BlockedRole"}));
    schema.getTable("Items").insert(new Row().setString("id", "i2").setString("title", "unowned"));

    assertThrows(MolgenisException.class, () -> schema.deleteRole("BlockedRole"));

    assertNotNull(schema.getRoleInfo("BlockedRole"), "role should still exist after failed delete");

    schema.getTable("Items").delete(new Row().setString("id", "i1"));
    assertDoesNotThrow(() -> schema.deleteRole("BlockedRole"));
  }

  @Test
  void deleteRoleFailsWhenMgRolesStillReferenceItAfterRevoke() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema("TestRlsDeleteRoleBlockedAfterRevoke");
    schema.create(table("Items").add(column("id").setPkey()).add(column("title")));
    schema.createRole("BlockedRole");
    schema.grant("BlockedRole", new TablePermission("Items").select(true).rowLevel(true));

    schema
        .getTable("Items")
        .insert(
            new Row()
                .setString("id", "i1")
                .setString("title", "owned")
                .set(MG_ROLES, new String[] {"BlockedRole"}));

    // revoke the grant first: this must NOT let the dangling mg_roles reference slip through
    schema.revoke("BlockedRole", "Items");

    assertThrows(MolgenisException.class, () -> schema.deleteRole("BlockedRole"));
    assertNotNull(schema.getRoleInfo("BlockedRole"), "role should still exist after failed delete");

    schema.getTable("Items").delete(new Row().setString("id", "i1"));
    assertDoesNotThrow(() -> schema.deleteRole("BlockedRole"));
  }

  @Test
  void revokingRlsOnRootRemovesAccessAcrossTree() {
    database.becomeAdmin();
    String root = "RevokeParent";
    String child = "RevokeChild";
    String roleE = "InheritTeamE";
    Username userE = new Username("rls_inherit_e");
    Schema schema = database.dropCreateSchema("TestRlsInheritRevoke");
    if (!database.hasUser(userE)) {
      database.addUser(userE);
    }

    schema.create(table(root).add(column("id").setPkey()).add(column("title")));
    schema.create(table(child).setInheritName(root).add(column("childField")));

    schema.createRole(roleE);
    schema.grant(
        roleE,
        new TablePermission(root)
            .select(true)
            .insert(true)
            .update(true)
            .delete(true)
            .rowLevel(true));
    schema.addMember(userE, roleE);

    // Sanity: grant propagated — can read the subclass.
    database.setActiveUser(userE);
    database.tx(
        db ->
            assertDoesNotThrow(
                () -> db.getSchema(schema.getName()).getTable(child).retrieveRows()));

    database.becomeAdmin();
    schema.revoke(roleE, root);

    // getRoleInfo only surfaces root-table grants; after revoke, none remain.
    Role info = schema.getRoleInfo(roleE);
    assertTrue(
        info.permissions().stream().noneMatch(p -> root.equals(p.table())),
        "revoke should remove the root permission");

    // Subclass access must also be gone — the user should no longer be able to read it.
    database.setActiveUser(userE);
    database.tx(
        db ->
            assertThrows(
                Exception.class,
                () -> db.getSchema(schema.getName()).getTable(child).retrieveRows()));
  }
}
