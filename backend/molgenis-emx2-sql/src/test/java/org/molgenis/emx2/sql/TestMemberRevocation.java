package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Username;

public class TestMemberRevocation {

  private static final String SCHEMA_NAME = TestMemberRevocation.class.getSimpleName();
  private static final Username MANAGER_A = new Username(SCHEMA_NAME + "_managerA");
  private static final Username MANAGER_B = new Username(SCHEMA_NAME + "_managerB");
  private static final Username OWNER_O = new Username(SCHEMA_NAME + "_owner");
  private static final Username TARGET = new Username(SCHEMA_NAME + "_target");
  private static final Username TARGET_OF_OWNER = new Username(SCHEMA_NAME + "_targetOfOwner");

  private static Database database;

  @BeforeAll
  public static void setUp() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    for (Username user : List.of(MANAGER_A, MANAGER_B, OWNER_O, TARGET, TARGET_OF_OWNER)) {
      database.addUser(user);
    }
    schema.addMember(MANAGER_A, MANAGER.toString());
    schema.addMember(MANAGER_B, MANAGER.toString());
    schema.addMember(OWNER_O, OWNER.toString());
  }

  @Test
  void memberAddedByOneManager_isRemovedByAnotherManager() {
    addAs(MANAGER_A, TARGET, VIEWER.toString());
    assertTrue(canSeeSchema(TARGET));

    removeAs(MANAGER_B, TARGET);

    assertFalse(isMember(TARGET));
    assertFalse(canSeeSchema(TARGET));
  }

  @Test
  void memberAddedByManager_isRemovedByAdmin() {
    addAs(MANAGER_A, TARGET, VIEWER.toString());
    assertTrue(canSeeSchema(TARGET));

    removeAs(null, TARGET);

    assertFalse(isMember(TARGET));
    assertFalse(canSeeSchema(TARGET));
  }

  @Test
  void memberAddedByOwner_isRemovedByManager() {
    addAs(OWNER_O, TARGET_OF_OWNER, VIEWER.toString());
    assertTrue(canSeeSchema(TARGET_OF_OWNER));

    removeAs(MANAGER_A, TARGET_OF_OWNER);

    assertFalse(isMember(TARGET_OF_OWNER));
    assertFalse(canSeeSchema(TARGET_OF_OWNER));
  }

  @Test
  void roleOfMember_changedByAnotherManagerThanTheOneWhoAddedThem_replacesTheOldRole() {
    addAs(MANAGER_A, TARGET, VIEWER.toString());

    addAs(MANAGER_B, TARGET, EDITOR.toString());

    List<Member> memberships =
        schemaAs(null).getMembers().stream().filter(m -> m.getUsername().equals(TARGET)).toList();
    assertEquals(1, memberships.size(), memberships.toString());
    assertEquals(EDITOR.toString(), memberships.get(0).getRole());
    assertEquals(EDITOR.toString(), schemaAs(null).getRoleForUser(TARGET));
  }

  @Test
  void roleOfMember_changedByAdmin_replacesTheRoleTheManagerGave() {
    addAs(MANAGER_A, TARGET, VIEWER.toString());

    addAs(null, TARGET, EDITOR.toString());

    List<Member> memberships =
        schemaAs(null).getMembers().stream().filter(m -> m.getUsername().equals(TARGET)).toList();
    assertEquals(1, memberships.size(), memberships.toString());
    assertEquals(EDITOR.toString(), memberships.get(0).getRole());
  }

  private static void addAs(Username actor, Username target, String role) {
    schemaAs(actor).addMember(target, role);
  }

  private static void removeAs(Username actor, Username target) {
    schemaAs(actor).removeMembers(new Member(target, null));
  }

  private static Schema schemaAs(Username actor) {
    if (actor == null) {
      database.becomeAdmin();
    } else {
      database.setActiveUser(actor);
    }
    return database.getSchema(SCHEMA_NAME);
  }

  private static boolean isMember(Username user) {
    return schemaAs(null).getMembers().stream().anyMatch(m -> m.getUsername().equals(user));
  }

  private static boolean canSeeSchema(Username user) {
    boolean visible = schemaAs(user) != null;
    database.becomeAdmin();
    return visible;
  }
}
