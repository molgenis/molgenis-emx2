package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.Constants.IS_CHANGELOG_ENABLED;
import static org.molgenis.emx2.Constants.TEXT_SEARCH_COLUMN_NAME;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.TEXT_SEARCH;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;

/**
 * A blood sample inherits from a sample. A sample points to a box, and a blood sample to persons,
 * that have the study in their key.
 */
class SqlSearchTest {

  private static final String SCHEMA_NAME = SqlSearchTest.class.getSimpleName();
  private static final String BLOOD = "Blood";
  private static final String BOXES = "Boxes";
  private static final String TUBES = "Tubes";
  private static final String ID = "id";
  private static final int MANY = SqlQuery.MAX_KEYS_FOR_OVERLAP + 20;

  private static Database database;
  private static Schema schema;

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    schema = database.dropCreateSchema(SCHEMA_NAME);
    schema.create(
        table("Studies", column(ID).setPkey(), column("title")),
        table(
            "Persons",
            column("study").setType(REF).setRefTable("Studies").setPkey(),
            column("nr").setType(INT).setPkey(),
            column("name")),
        table(BOXES, column(ID).setPkey(), column("colour")),
        table(
            "Samples",
            column(ID).setPkey(),
            column("note"),
            column("tissue").setType(ONTOLOGY).setRefTable("Tissues"),
            column("box").setType(REF).setRefTable(BOXES)),
        table(
                BLOOD,
                column("remark"),
                column("donor").setType(REF).setRefTable("Persons"),
                column("relatives").setType(REF_ARRAY).setRefTable("Persons"),
                column("spares").setType(REF_ARRAY).setRefTable(BOXES),
                column("tests").setType(ONTOLOGY_ARRAY).setRefTable("Tests"))
            .setInheritName("Samples"),
        table(TUBES, column(ID).setPkey(), column("splitFrom").setType(REF).setRefTable(TUBES)));
    schema
        .getTable("Tissues")
        .insert(row("name", "organ"), row("name", "liver", "parent", "organ", "label", "hepatic"));
    schema.getTable("Tests").insert(row("name", "hb", "label", "haemoglobin"));
    schema.getTable("Studies").insert(row(ID, "alpha", "title", "first"), row(ID, "beta"));
    schema
        .getTable("Persons")
        .insert(
            row("study", "alpha", "nr", 7001, "name", "ann"),
            row("study", "beta", "nr", 7002, "name", "bob"));
    List<Row> boxes = new ArrayList<>(List.of(row(ID, "cold", "colour", "red")));
    for (int i = 0; i < MANY; i++) {
      boxes.add(row(ID, "shelf" + i));
    }
    schema.getTable(BOXES).insert(boxes);
    schema
        .getTable(BLOOD)
        .insert(
            row(
                ID,
                "b1",
                "note",
                "frozen",
                "remark",
                "urgent",
                "donor.study",
                "alpha",
                "donor.nr",
                7001),
            row(ID, "b2", "note", "fresh", "tissue", "liver", "box", "cold", "tests", "hb"),
            row(ID, "b3", "relatives.study", "beta", "relatives.nr", 7002, "spares", "cold"),
            row(ID, "b4", "box", "shelf7"),
            row(ID, "b5", "spares", "shelf8"));
    schema.getTable(TUBES).insert(row(ID, "t1"), row(ID, "t2", "splitFrom", "t1"));
  }

  @ParameterizedTest
  @CsvSource({
    "urgent, b1",
    "frozen, b1",
    "b1, b1",
    "alpha, b1",
    "7001, b1",
    "beta, b3",
    "7002, b3",
    "cold, b2 b3",
    "liver, b2",
    "hepatic, b2",
    "organ, b2",
    "haemoglobin, b2",
    "shelf, b4 b5",
    "shelf7, b4",
    "nothing, ''"
  })
  void aSearchFindsOwnFields_keysOfLinks_andTheTextOfOntologies(String term, String ids) {
    assertEquals(ids, found(BLOOD, term));
  }

  @ParameterizedTest
  @CsvSource({"ann", "first", "red"})
  void aSearchFindsNoOtherFieldOfALinkedTable(String term) {
    assertEquals("", found(BLOOD, term));
  }

  @Test
  void aSearchInTheTableThatIsInherited_findsItsOwnFieldsAndLinks() {
    assertEquals("b2", found("Samples", "cold"));
    assertEquals("b1", found("Samples", "frozen"));
    assertEquals("", found("Samples", "urgent"));
  }

  @Test
  void eachTermMustBeFound_inAnyFieldOrLink() {
    assertEquals("b1", foundByAll(BLOOD, "frozen", "urgent"));
    assertEquals("b2", foundByAll(BLOOD, "fresh", "cold", "organ"));
    assertEquals("", foundByAll(BLOOD, "frozen", "cold"));
  }

  @Test
  void aSearchFindsTheRowsThatPointToARowOfTheSameTable() {
    assertEquals("t1 t2", found(TUBES, "t1"));
    assertEquals("t2", found(TUBES, "t2"));
  }

  @Test
  void theStoredTextHoldsOwnFieldsOnly() {
    String text = storedTexts(schema.getTable("Samples"));
    assertTrue(text.contains("fresh"), text);
    assertFalse(text.contains("cold"), text);
    assertFalse(text.contains("liver"), text);
  }

  @Test
  void aColumnThatBecomesALinkAndBack_leavesAndEntersTheStoredText_withoutAChangeInTheLog() {
    Schema changing = database.dropCreateSchema(SCHEMA_NAME + "_changing");
    changing.getMetadata().setSetting(IS_CHANGELOG_ENABLED, "true");
    changing.create(
        table(BOXES, column(ID).setPkey()), table(TUBES, column(ID).setPkey(), column("box")));
    changing.getTable(BOXES).insert(row(ID, "cold"));
    changing.getTable(TUBES).insert(row(ID, "t1", "box", "cold"));
    int changes = changing.getChangesCount();
    assertTrue(changes > 0);

    changing
        .getTable(TUBES)
        .getMetadata()
        .alterColumn(column("box").setType(REF).setRefTable(BOXES));
    assertFalse(storedTexts(changing.getTable(TUBES)).contains("cold"));
    assertEquals(1, changing.getTable(TUBES).search("cold").retrieveRows().size());

    changing.getTable(TUBES).getMetadata().alterColumn(column("box"));
    assertTrue(storedTexts(changing.getTable(TUBES)).contains("cold"));
    assertEquals(changes, changing.getChangesCount());
  }

  @Test
  void aSearchFindsANewRow_afterAColumnHasANewName() {
    Schema renaming = database.dropCreateSchema(SCHEMA_NAME + "_renaming");
    renaming.create(table(BOXES, column(ID).setPkey(), column("colour")));
    renaming.getTable(BOXES).getMetadata().alterColumn("colour", column("paint"));
    renaming.getTable(BOXES).insert(row(ID, "cold", "paint", "red"));
    assertEquals(1, renaming.getTable(BOXES).search("red").retrieveRows().size());
  }

  private static String storedTexts(Table table) {
    return table.select(s(TEXT_SEARCH_COLUMN_NAME)).retrieveRows().toString();
  }

  private static String found(String table, String term) {
    String ids = ids(schema.getTable(table).select(s(ID)).search(term).retrieveRows());
    assertEquals(ids, idsIn(schema.query(table, s(ID)).search(term).retrieveJSON()));
    assertEquals(ids, foundByAll(table, term));
    return ids;
  }

  private static String foundByAll(String table, String... terms) {
    String ids =
        ids(schema.getTable(table).select(s(ID)).where(f(TEXT_SEARCH, terms)).retrieveRows());
    assertEquals(
        ids, idsIn(schema.query(table, s(ID)).where(f(TEXT_SEARCH, terms)).retrieveJSON()));
    assertEquals(
        ids,
        ids(schema.getTable(table).select(s(ID)).search(String.join(" ", terms)).retrieveRows()));
    return ids;
  }

  private static String ids(List<Row> rows) {
    return String.join(" ", rows.stream().map(found -> found.getString(ID)).sorted().toList());
  }

  private static String idsIn(String json) {
    return String.join(
        " ",
        Pattern.compile("\"id\": *\"(\\w+)\"")
            .matcher(json)
            .results()
            .map(match -> match.group(1))
            .sorted()
            .toList());
  }
}
