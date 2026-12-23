package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.FilterBean.or;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;

/** A filter on a linked table gives the same rows when it selects one linked row or many. */
class SqlReferenceFilterTest {

  private static final String SCHEMA_NAME = SqlReferenceFilterTest.class.getSimpleName();
  private static final int MANY = 120;
  private static final String BOXES = "Boxes";
  private static final String ID = "id";
  private static final String GROUP = "group";

  private static Schema schema;

  @BeforeAll
  static void setup() {
    schema = TestDatabaseFactory.getTestDatabase().dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table("Things", column(ID).setPkey(), column(GROUP)),
        table(
            "Sites",
            column("region").setPkey(),
            column("nr").setType(INT).setPkey(),
            column(GROUP)),
        table(
            BOXES,
            column(ID).setPkey(),
            column("thing").setType(REF).setRefTable("Things"),
            column("things").setType(REF_ARRAY).setRefTable("Things"),
            column("site").setType(REF).setRefTable("Sites"),
            column("sites").setType(REF_ARRAY).setRefTable("Sites")));
    addRefBacks("Things", "thing", "things");
    addRefBacks("Sites", "site", "sites");

    List<Row> things = new ArrayList<>();
    List<Row> sites = new ArrayList<>();
    for (int i = 1; i <= MANY; i++) {
      things.add(row(ID, "t" + i, GROUP, "many"));
      sites.add(row("region", "x", "nr", i, GROUP, "many"));
    }
    things.addAll(List.of(row(ID, "solo", GROUP, "one"), row(ID, "rest", GROUP, "rest")));
    sites.add(row("region", "y", "nr", 1, GROUP, "one"));
    sites.add(row("region", "y", "nr", 2, GROUP, "rest"));
    schema.getTable("Things").insert(things);
    schema.getTable("Sites").insert(sites);
    schema
        .getTable(BOXES)
        .insert(
            box("b1", "t1", "x", 1)
                .set("things", "t2,rest")
                .set("sites.region", "x,y")
                .set("sites.nr", "2,2"),
            box("b2", "solo", "y", 1)
                .set("things", "solo")
                .set("sites.region", "y")
                .set("sites.nr", "1"),
            box("b3", "rest", "y", 2)
                .set("things", "rest")
                .set("sites.region", "y")
                .set("sites.nr", "2"),
            row(ID, "b4"));
  }

  private static void addRefBacks(String table, String ref, String refArray) {
    schema
        .getTable(table)
        .getMetadata()
        .add(
            column("boxOfRef").setType(REFBACK).setRefTable(BOXES).setRefBack(ref),
            column("boxesOfArray").setType(REFBACK).setRefTable(BOXES).setRefBack(refArray));
  }

  private static Row box(String id, String thing, String region, int nr) {
    return row(ID, id, "thing", thing, "site.region", region, "site.nr", nr);
  }

  /** Reads JSON, because {@code retrieveRows} joins the linked tables and has no such filter. */
  private static String found(String table, String column, Filter filter) throws IOException {
    String json = schema.getTable(table).query().select(s(column)).where(filter).retrieveJSON();
    return new ObjectMapper()
        .readTree(json).findValuesAsText(column).stream()
            .distinct()
            .sorted()
            .collect(Collectors.joining(" "));
  }

  @ParameterizedTest
  @CsvSource({
    "thing,many,b1", "things,many,b1", "site,many,b1", "sites,many,b1",
    "thing,one,b2", "things,one,b2", "site,one,b2", "sites,one,b2",
    "thing,rest,b3", "things,rest,b1 b3", "site,rest,b3", "sites,rest,b1 b3",
    "thing,none,''", "things,none,''", "site,none,''", "sites,none,''"
  })
  void aFilterOnALinkedTable_findsTheRowsThatLinkToIt(String link, String group, String boxes)
      throws IOException {
    assertEquals(boxes, found(BOXES, ID, f(link, f(GROUP, EQUALS, group))));
  }

  @ParameterizedTest
  @CsvSource({
    "Things,id,boxOfRef,t1", "Things,id,boxesOfArray,rest t2",
    "Sites,group,boxOfRef,many", "Sites,group,boxesOfArray,many rest"
  })
  void aFilterOnARefback_findsTheRowsThatAreLinkedTo(
      String table, String column, String refBack, String expected) throws IOException {
    assertEquals(expected, found(table, column, f(refBack, f(ID, EQUALS, "b1"))));
  }

  @Test
  void aFilterOnManyLinkedRows_worksInsideOr_andBelowAnotherLink() throws IOException {
    Filter many = f("things", f(GROUP, EQUALS, "many"));
    assertEquals("b1 b4", found(BOXES, ID, or(many, f(ID, EQUALS, "b4"))));
    assertEquals("rest t2", found("Things", ID, f("boxesOfArray", many)));
    assertEquals("t1", found("Things", ID, f("boxOfRef", many)));
  }

  @Test
  void aCountAndACube_useTheSameFilter() {
    Filter many = f("things", f(GROUP, EQUALS, "many"));
    assertEquals(
        "{\"Boxes_agg\": {\"count\": 1}}",
        schema.agg(BOXES).select(s("count")).where(many).retrieveJSON());
    assertEquals(
        "{\"Boxes_cube\":[{\"_count\":1}]}",
        schema.cube(BOXES).select(s("_count")).where(many).retrieveJSON());
  }
}
