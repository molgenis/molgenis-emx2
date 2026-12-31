package org.molgenis.emx2.datamodels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Row.row;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.datamodels.profiles.SchemaFromProfile;
import org.molgenis.emx2.sql.TestDatabaseFactory;

class LifelinesOrdersTest {

  private static final String SCHEMA_NAME = LifelinesOrdersTest.class.getSimpleName();
  private static final String ORDER = "Order";
  private static final String ORDER_LINE = "Order line";
  private static final Username ALICE = new Username(SCHEMA_NAME + "_alice");
  private static final Username BOB = new Username(SCHEMA_NAME + "_bob");
  private static Database database;

  @BeforeAll
  static void beforeAll() {
    database = TestDatabaseFactory.getTestDatabase();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.migrate(new SchemaFromProfile("_profiles/lifelines_orders.yaml").create());
    addUserWithPersonalRole(schema, ALICE);
    addUserWithPersonalRole(schema, BOB);
  }

  private static void addUserWithPersonalRole(Schema schema, Username user) {
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    String role = user.value();
    schema.createRole(role);
    for (String table : List.of(ORDER, ORDER_LINE)) {
      schema.grant(
          role,
          new TablePermission(table)
              .select(true)
              .insert(true)
              .update(true)
              .delete(true)
              .rowLevel(true));
    }
    schema.addMember(user, role);
  }

  @BeforeEach
  void removeOrders() {
    database.becomeAdmin();
    table(ORDER_LINE).truncate();
    table(ORDER).truncate();
  }

  @AfterEach
  void afterEach() {
    database.becomeAdmin();
  }

  @Test
  void newOrderIsADraftWithOwnNumberAndCreationDate() {
    database.setActiveUser(ALICE);
    String first = createOrder(ALICE);
    String second = createOrder(ALICE);

    assertTrue(first.matches("[0-9]{8}"));
    assertNotEquals(first, second);
    Row order = table(ORDER).retrieveRows().getFirst();
    assertEquals("Draft", order.getString("state"));
    assertNotNull(order.getDate("creationDate"));
    assertNull(order.getDate("updateDate"));
    assertNull(order.getDate("submissionDate"));
  }

  @Test
  void orderKeepsItsFilters() {
    database.setActiveUser(ALICE);
    table(ORDER)
        .insert(
            row("user", ALICE.value())
                .setStringArray("ageAtBaseline", "18-64", "65+")
                .setInt("yearOfBirthFrom", 1950)
                .setStringArray("subcohorts", "subcohortugli_group")
                .setIntArray("hiddenAssessments", new Integer[] {1, 2}));

    Row order = table(ORDER).retrieveRows().getFirst();
    assertEquals(List.of("18-64", "65+"), List.of(order.getStringArray("ageAtBaseline")));
    assertEquals(1950, order.getInteger("yearOfBirthFrom"));
    assertNull(order.getInteger("yearOfBirthTo"));
    assertEquals(List.of("subcohortugli_group"), List.of(order.getStringArray("subcohorts")));
    assertEquals(List.of(1, 2), List.of(order.getIntegerArray("hiddenAssessments")));
  }

  @Test
  void requestIdIsNotUniqueButOnlyHoldsNumbers() {
    Table orders = table(ORDER);
    orders.insert(row("user", "a", "requestId", "0123"), row("user", "b", "requestId", "0123"));
    assertEquals(2, orders.retrieveRows().size());

    Row invalid = row("user", "a", "requestId", "12a");
    assertThrows(MolgenisException.class, () -> orders.insert(invalid));
  }

  @Test
  void lineNeedsAnExistingOrder() {
    Table lines = table(ORDER_LINE);
    Row withoutOrder = row("variableId", 1, "assessmentId", 1);
    Row unknownOrder = line("unknown", 1, 1);
    assertThrows(MolgenisException.class, () -> lines.insert(withoutOrder));
    assertThrows(MolgenisException.class, () -> lines.insert(unknownOrder));
  }

  @Test
  void usersOnlySeeTheirOwnOrdersAndLines() {
    database.setActiveUser(ALICE);
    String orderOfAlice = createOrder(ALICE);
    table(ORDER_LINE).insert(line(orderOfAlice, 1, 1), line(orderOfAlice, 1, 2));

    database.setActiveUser(BOB);
    assertTrue(table(ORDER).retrieveRows().isEmpty());
    assertTrue(table(ORDER_LINE).retrieveRows().isEmpty());
    String orderOfBob = createOrder(BOB);

    database.setActiveUser(ALICE);
    assertEquals(List.of(orderOfAlice), orderNumbers());
    assertEquals(2, table(ORDER_LINE).retrieveRows().size());

    database.becomeAdmin();
    assertEquals(2, table(ORDER).retrieveRows().size());
    assertTrue(orderNumbers().contains(orderOfBob));
  }

  @Test
  void usersCannotChangeOrDeleteOrdersOfOthers() {
    database.setActiveUser(ALICE);
    String orderOfAlice = createOrder(ALICE);

    database.setActiveUser(BOB);
    tryIgnoringRefusal(
        () -> table(ORDER).update(row("orderNumber", orderOfAlice, "user", "x", "name", "x")));
    tryIgnoringRefusal(() -> table(ORDER).delete(row("orderNumber", orderOfAlice)));

    database.becomeAdmin();
    Row order = table(ORDER).retrieveRows().getFirst();
    assertEquals(orderOfAlice, order.getString("orderNumber"));
    assertNull(order.getString("name"));
  }

  @Test
  void userSubmitsAndDeletesOwnOrder() {
    database.setActiveUser(ALICE);
    String number = createOrder(ALICE);
    table(ORDER_LINE).insert(line(number, 1, 1));

    table(ORDER).update(row("orderNumber", number, "user", ALICE.value(), "state", "Submitted"));
    assertEquals("Submitted", table(ORDER).retrieveRows().getFirst().getString("state"));

    table(ORDER_LINE).delete(line(number, 1, 1));
    table(ORDER).delete(row("orderNumber", number));
    assertTrue(table(ORDER).retrieveRows().isEmpty());
  }

  /** Row level security may refuse a change with an error, or by matching no rows. */
  private static void tryIgnoringRefusal(Runnable change) {
    try {
      change.run();
    } catch (MolgenisException ignored) {
      // the test checks that the row is unchanged
    }
  }

  private static String createOrder(Username user) {
    List<String> before = orderNumbers();
    table(ORDER).insert(row("user", user.value()));
    return orderNumbers().stream()
        .filter(number -> !before.contains(number))
        .findFirst()
        .orElseThrow();
  }

  private static List<String> orderNumbers() {
    return table(ORDER).retrieveRows().stream().map(r -> r.getString("orderNumber")).toList();
  }

  private static Row line(String orderNumber, int variableId, int assessmentId) {
    return row("order", orderNumber, "variableId", variableId, "assessmentId", assessmentId);
  }

  private static Table table(String name) {
    return database.getSchema(SCHEMA_NAME).getTable(name);
  }
}
