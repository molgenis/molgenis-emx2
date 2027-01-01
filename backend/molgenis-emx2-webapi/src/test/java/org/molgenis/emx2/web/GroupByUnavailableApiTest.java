package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.STRING;
import static org.molgenis.emx2.Constants.MOLGENIS_ADMIN_PW;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_PW_DEFAULT;

import io.restassured.response.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.sql.SqlDatabase;
import org.molgenis.emx2.sql.groupby.GroupBySettings;
import org.molgenis.emx2.utils.EnvironmentProperty;

@Tag("slow")
class GroupByUnavailableApiTest extends ApiTestBase {

  private static final String SCHEMA_NAME = GroupByUnavailableApiTest.class.getSimpleName();
  private static final String EVENTS = "Events";
  private static final String KINDS = "Kinds";
  private static final int PLACES = GroupBySettings.maxConcurrentGroupedCounts();
  private static final String SLOW_GROUP_BY =
      "{ Events_groupBy { _by(path: \\\"kind\\\") { name } } }";
  private static final String WRONG_GROUP_BY =
      "wrong: Events_groupBy { _by(path: \\\"unknown\\\") { name } }";

  @BeforeAll
  static void createSchema() {
    database.becomeAdmin();
    Schema schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table(KINDS).add(column("id").setPkey()),
        table(EVENTS)
            .add(column("id").setPkey())
            .add(column("kind").setType(REF).setRefTable(KINDS)));
    schema.getTable(KINDS).insert(row("id", "k1"));
    schema.getTable(EVENTS).insert(row("id", "e1", "kind", "k1"));
  }

  @Test
  void aGroupedCountThatCannotBeAnsweredNowGets503AndAWrongOneGets400() throws Exception {
    String password =
        (String) EnvironmentProperty.getParameter(MOLGENIS_ADMIN_PW, ADMIN_PW_DEFAULT, STRING);
    login(database.getAdminUserName(), password);

    post("{ " + WRONG_GROUP_BY + " }").then().statusCode(400);
    post(SLOW_GROUP_BY).then().statusCode(200);

    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (ExecutorService executor = Executors.newCachedThreadPool()) {
      try {
        executor.submit(() -> lockEvents(locked, release));
        assertTrue(locked.await(30, TimeUnit.SECONDS));

        assertUnavailable(
            post("{ Events_groupBy(timeout: 1) { _count } }"), "did not finish within");
        post("{ " + WRONG_GROUP_BY + " busy: Events_groupBy(timeout: 1) { _count } }")
            .then()
            .statusCode(503);

        List<Future<Response>> running = new ArrayList<>();
        for (int i = 0; i < PLACES; i++) {
          running.add(executor.submit(() -> post(SLOW_GROUP_BY)));
        }
        awaitBlockedQueries(PLACES);
        assertUnavailable(
            post("{ Events_groupBy(timeout: 1) { _count } }"), "ran " + PLACES + " grouped counts");
        for (Future<Response> groupBy : running) {
          assertUnavailable(groupBy.get(60, TimeUnit.SECONDS), "did not finish within");
        }
      } finally {
        release.countDown();
      }
    }
  }

  private static Response post(String query) {
    return given()
        .sessionId(sessionId)
        .body("{\"query\":\"" + query + "\"}")
        .post("/" + SCHEMA_NAME + "/graphql");
  }

  private static void assertUnavailable(Response response, String message) {
    response.then().statusCode(503);
    assertTrue(response.asString().contains(message), response.asString());
  }

  /** A lock on their table keeps the queries waiting. */
  private static void lockEvents(CountDownLatch locked, CountDownLatch release) {
    ((SqlDatabase) database)
        .getJooq()
        .transaction(
            config -> {
              DSL.using(config)
                  .execute(
                      "lock table {0} in access exclusive mode",
                      DSL.table(DSL.name(SCHEMA_NAME, EVENTS)));
              locked.countDown();
              release.await(60, TimeUnit.SECONDS);
            });
  }

  private static void awaitBlockedQueries(int number) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
    while (System.nanoTime() < deadline) {
      int blocked =
          ((SqlDatabase) database)
              .getJooq()
              .fetchOne(
                  "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and query like {0}",
                  DSL.inline("%" + SCHEMA_NAME + "%"))
              .get(0, Integer.class);
      if (blocked >= number) {
        return;
      }
      Thread.sleep(50);
    }
    fail("The grouped counts did not reach the locked table");
  }
}
