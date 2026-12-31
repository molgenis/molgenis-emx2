package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Privileges.EDITOR;
import static org.molgenis.emx2.Privileges.MANAGER;
import static org.molgenis.emx2.Privileges.OWNER;
import static org.molgenis.emx2.Privileges.VIEWER;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Member;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Username;

public class TestMemberRevocation {

  private static final String SCHEMA_NAME = TestMemberRevocation.class.getSimpleName();
  private static final String OTHER_SCHEMA_NAME = SCHEMA_NAME + "_other";
  private static final String CUSTOM_ROLE_SCHEMA_NAME = SCHEMA_NAME + "_customRole";
  private static final String LAST_OWNER_SCHEMA_NAME = SCHEMA_NAME + "_lastOwner";
  private static final String VIEWER_SCHEMA_NAME = SCHEMA_NAME + "_viewer";
  private static final Username MANAGER_A = new Username(SCHEMA_NAME + "_managerA");
  private static final Username MANAGER_OF_OTHER = new Username(SCHEMA_NAME + "_managerOfOther");
  private static final Username OWNER_O = new Username(SCHEMA_NAME + "_owner");
  private static final Username LAST_OWNER = new Username(SCHEMA_NAME + "_lastOwner");
  private static final Username VIEWER_V = new Username(SCHEMA_NAME + "_viewer");
  private static final Username TARGET = new Username(SCHEMA_NAME + "_target");
  private static final String NURSE = "Nurse";

  private static Database database;

  @BeforeAll
  public static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    for (Username user :
        List.of(MANAGER_A, MANAGER_OF_OTHER, OWNER_O, LAST_OWNER, VIEWER_V, TARGET)) {
      database.addUser(user);
    }
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.addMember(MANAGER_A, MANAGER.toString());
    schema.addMember(OWNER_O, OWNER.toString());
    schema.addMember(VIEWER_V, VIEWER.toString());
    database.dropCreateSchema(OTHER_SCHEMA_NAME).addMember(MANAGER_OF_OTHER, MANAGER.toString());
  }

  @Test
  void memberAddedByAdmin_isRemovedByManager() {
    addAs(null, SCHEMA_NAME, TARGET, VIEWER.toString());
    assertTrue(canSeeSchema(TARGET));

    removeAs(MANAGER_A, TARGET);

    assertFalse(isMember(TARGET));
    assertFalse(canSeeSchema(TARGET));
  }

  @Test
  void memberAddedByManager_isRemovedByAdmin() {
    addAs(MANAGER_A, SCHEMA_NAME, TARGET, VIEWER.toString());
    assertTrue(canSeeSchema(TARGET));

    removeAs(null, TARGET);

    assertFalse(isMember(TARGET));
    assertFalse(canSeeSchema(TARGET));
  }

  @Test
  void memberAddedByOwner_isRemovedByManager() {
    addAs(OWNER_O, SCHEMA_NAME, TARGET, VIEWER.toString());
    assertTrue(canSeeSchema(TARGET));

    removeAs(MANAGER_A, TARGET);

    assertFalse(isMember(TARGET));
    assertFalse(canSeeSchema(TARGET));
  }

  @Test
  void memberAddedByLastOwner_isRemovedByAdmin_afterThatOwnerLeft() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(LAST_OWNER_SCHEMA_NAME);
    schema.addMember(LAST_OWNER, OWNER.toString());
    addAs(LAST_OWNER, LAST_OWNER_SCHEMA_NAME, TARGET, VIEWER.toString());

    database.becomeAdmin();
    schema.removeMembers(new Member(LAST_OWNER, null));
    schema.removeMembers(new Member(TARGET, null));

    assertEquals(List.of(), schema.getMembers());
  }

  @Test
  void memberAddedByAdmin_cannotBeMadeOwnerByManager() {
    addAs(null, SCHEMA_NAME, TARGET, VIEWER.toString());

    assertThrows(
        MolgenisException.class, () -> addAs(MANAGER_A, SCHEMA_NAME, TARGET, OWNER.toString()));

    assertEquals(VIEWER.toString(), schemaAs(null, SCHEMA_NAME).getRoleForUser(TARGET));
  }

  @Test
  void roleOfMemberAddedByManager_changedByAdmin_replacesTheOldRole() {
    addAs(MANAGER_A, SCHEMA_NAME, TARGET, VIEWER.toString());

    addAs(null, SCHEMA_NAME, TARGET, EDITOR.toString());

    List<Member> memberships =
        schemaAs(null, SCHEMA_NAME).getMembers().stream()
            .filter(m -> m.getUsername().equals(TARGET))
            .toList();
    assertEquals(1, memberships.size(), memberships.toString());
    assertEquals(EDITOR.toString(), memberships.get(0).getRole());
  }

  @Test
  void viewer_cannotRemoveAMember() {
    addAs(MANAGER_A, SCHEMA_NAME, TARGET, VIEWER.toString());

    assertThrows(MolgenisException.class, () -> removeAs(VIEWER_V, TARGET));

    assertTrue(isMember(TARGET));
    assertTrue(canSeeSchema(TARGET));
  }

  @Test
  void managerOfAnotherSchema_cannotRemoveAMember() {
    addAs(MANAGER_A, SCHEMA_NAME, TARGET, VIEWER.toString());

    assertThrows(MolgenisException.class, () -> removeAs(MANAGER_OF_OTHER, TARGET));

    assertTrue(isMember(TARGET));
    assertTrue(canSeeSchema(TARGET));
  }

  @Test
  void schemaWithAMemberOfACustomRoleAddedByOwner_canBeDropped() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(CUSTOM_ROLE_SCHEMA_NAME);
    schema.createRole(NURSE);
    schema.addMember(OWNER_O, OWNER.toString());

    addAs(OWNER_O, CUSTOM_ROLE_SCHEMA_NAME, TARGET, NURSE);

    database.becomeAdmin();
    database.dropSchema(CUSTOM_ROLE_SCHEMA_NAME);
    assertNull(database.getSchema(CUSTOM_ROLE_SCHEMA_NAME));
  }

  @Test
  void schemaWithAViewerAddedByManager_canBeDropped() {
    database.becomeAdmin();
    database.dropCreateSchema(VIEWER_SCHEMA_NAME).addMember(MANAGER_A, MANAGER.toString());

    addAs(MANAGER_A, VIEWER_SCHEMA_NAME, TARGET, VIEWER.toString());

    database.becomeAdmin();
    database.dropSchema(VIEWER_SCHEMA_NAME);
    assertNull(database.getSchema(VIEWER_SCHEMA_NAME));
  }

  private static void addAs(Username actor, String schemaName, Username target, String role) {
    schemaAs(actor, schemaName).addMember(target, role);
  }

  private static void removeAs(Username actor, Username target) {
    Schema schema = schemaAs(null, SCHEMA_NAME);
    actAs(actor);
    schema.removeMembers(new Member(target, null));
  }

  private static Schema schemaAs(Username actor, String schemaName) {
    actAs(actor);
    return database.getSchema(schemaName);
  }

  private static void actAs(Username actor) {
    if (actor == null) {
      database.becomeAdmin();
    } else {
      database.setActiveUser(actor);
    }
  }

  private static boolean isMember(Username user) {
    return schemaAs(null, SCHEMA_NAME).getMembers().stream()
        .anyMatch(m -> m.getUsername().equals(user));
  }

  private static boolean canSeeSchema(Username user) {
    boolean visible = schemaAs(user, SCHEMA_NAME) != null;
    database.becomeAdmin();
    return visible;
  }
}
