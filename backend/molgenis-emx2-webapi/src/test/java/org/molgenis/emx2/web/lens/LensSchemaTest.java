package org.molgenis.emx2.web.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.TableMetadata.table;

import io.restassured.response.Response;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;

@Tag("slow")
class LensSchemaTest extends LensApiTestBase {

  private static final String SCHEMA = LensSchemaTest.class.getSimpleName();
  private static final String TERMS_SCHEMA = SCHEMA + "_terms";
  private static final String UNMAPPED = SCHEMA + "_unmapped";
  private static final String VIEWER = "LensSchemaViewer";
  private static final String BLOCKS_ONLY = "LensSchemaRangeAndBlocks";
  private static final String WITHOUT_TERMS = "LensSchemaWithoutTerms";
  private static final String SELECT_ONLY = "LensSchemaSelectOnly";
  private static final String PARENT_GRANTS = "LensSchemaParentGrants";
  private static final String SCHEMA_LATE_SUBCLASS = SCHEMA + "_lateSubclass";

  private static final String SCHEMA_MATERIALS = SCHEMA + "_materials";

  private static final String MAPPING =
      """
      subject:
        table: Persons
        filters:
          sex: { path: sex, values: { F: woman, M: man, unknown: [null] } }
          illness: { path: visits.findings.illness, values: { airway: [flu, cold] } }
          sign: { path: visits.findings.signs, values: { first: cough, second: cough } }
          finding_age: { path: visits.findings.age }
          ward: { path: visits.ward }
          nickname: { path: nicknames }
          height: { path: height }
          joined: { path: joined }
          active: { path: active }
          climate: { path: homes.climate }
          guardian: { path: guardian }
          guardian_sex: { path: guardian.sex }
          years: { path: joined, type: age }
          waited: { path: waited }
        stratifiers:
          sex: { path: sex }
          illness: { path: visits.findings.illness, values: { airway: [flu, cold], none: [null] } }
          sign: { path: visits.findings.signs }
      tube:
        table: Tubes
        patient: donors
        filters:
          material: { path: material, values: { blood: serum, unlabelled: [null] } }
        stratifiers:
          material: { path: material }
      """;

  private static String viewer;

  @BeforeAll
  static void setUpSchema() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA);
    database.dropSchemaIfExists(TERMS_SCHEMA);
    database.dropSchemaIfExists(UNMAPPED);
    Schema terms = database.createSchema(TERMS_SCHEMA);
    terms.create(table("Terms", column("name").setPkey()).setTableType(TableType.ONTOLOGIES));
    terms.getTable("Terms").insert(row("name", "cough", "code", "R05"));
    for (String term : List.of("woman", "man", "fever", "serum", "tissue")) {
      terms.getTable("Terms").insert(row("name", term));
    }
    for (String term : List.of("flu", "cold")) {
      terms.getTable("Terms").insert(row("name", term, "code", "airway"));
    }
    database.createSchema(UNMAPPED);
    Schema schema = database.createSchema(SCHEMA);
    createTables(schema);
    insertRows(schema);
    insertEnrolments(schema);
    addUser(VIEWER);
    addUser(BLOCKS_ONLY);
    for (String name : List.of(SCHEMA, TERMS_SCHEMA, UNMAPPED)) {
      database.getSchema(name).addMember(new Username(VIEWER), Privileges.VIEWER.toString());
    }
    terms.addMember(new Username(BLOCKS_ONLY), Privileges.VIEWER.toString());
    schema.createRole(BLOCKS_ONLY);
    schema.grant(BLOCKS_ONLY, new TablePermission("Persons").select(true));
    schema.grant(BLOCKS_ONLY, new TablePermission("Tubes").select(true));
    schema.addMember(new Username(BLOCKS_ONLY), Privileges.RANGE.toString());
    schema.addMember(new Username(BLOCKS_ONLY), BLOCKS_ONLY);
    addUser(WITHOUT_TERMS);
    schema.addMember(new Username(WITHOUT_TERMS), Privileges.RANGE.toString());
    addUser(SELECT_ONLY);
    schema.addMember(new Username(SELECT_ONLY), BLOCKS_ONLY);
    terms.addMember(new Username(SELECT_ONLY), Privileges.VIEWER.toString());
    createSubclassAfterGrants();
    createMaterials();
    viewer = signIn(VIEWER);
  }

  private static void createTables(Schema schema) {
    schema.create(
        table("Clinics", column("country").setPkey(), column("town").setPkey(), column("climate")));
    schema.create(
        table(
            "Persons",
            column("code").setPkey(),
            column("sex").setType(ONTOLOGY).setRefSchemaName(TERMS_SCHEMA).setRefTable("Terms"),
            column("nicknames").setType(STRING_ARRAY),
            column("height").setType(INT),
            column("joined").setType(DATE),
            column("active").setType(BOOL),
            column("waited").setType(PERIOD),
            column("homes").setType(REF_ARRAY).setRefTable("Clinics")));
    schema
        .getTable("Persons")
        .getMetadata()
        .add(column("guardian").setType(REF).setRefTable("Persons"));
    schema.create(
        table(
            "Visits",
            column("nr").setPkey(),
            column("person").setType(REF).setRefTable("Persons")));
    schema.create(table("Special visits", column("ward")).setInheritName("Visits"));
    schema.create(table("Lab visits", column("remark")).setInheritName("Visits"));
    schema.create(table("Home visits", column("remark")).setInheritName("Visits"));
    schema.create(
        table(
            "Findings",
            column("nr").setPkey(),
            column("visit").setType(REF).setRefTable("Special visits"),
            column("illness").setType(ONTOLOGY).setRefSchemaName(TERMS_SCHEMA).setRefTable("Terms"),
            column("signs")
                .setType(ONTOLOGY_ARRAY)
                .setRefSchemaName(TERMS_SCHEMA)
                .setRefTable("Terms"),
            column("age").setType(INT)));
    schema
        .getTable("Persons")
        .getMetadata()
        .add(column("visits").setType(REFBACK).setRefTable("Visits").setRefBack("person"));
    schema
        .getTable("Special visits")
        .getMetadata()
        .add(column("findings").setType(REFBACK).setRefTable("Findings").setRefBack("visit"));
    schema.create(
        table(
            "Tubes",
            column("label").setPkey(),
            column("donors").setType(REF_ARRAY).setRefTable("Persons"),
            column("material")
                .setType(ONTOLOGY)
                .setRefSchemaName(TERMS_SCHEMA)
                .setRefTable("Terms")));
    schema
        .getTable("Persons")
        .getMetadata()
        .add(column("tubes").setType(REFBACK).setRefTable("Tubes").setRefBack("donors"));
  }

  private static void insertEnrolments(Schema schema) {
    schema.create(
        table(
            "Enrolments",
            column("clinic").setType(REF).setRefTable("Clinics").setPkey(),
            column("nr").setPkey(),
            column("seen").setType(BOOL)));
    for (int nr = 1; nr <= 11; nr++) {
      schema
          .getTable("Enrolments")
          .insert(
              row(
                  "clinic.country",
                  "nl",
                  "clinic.town",
                  "a",
                  "nr",
                  String.valueOf(nr),
                  "seen",
                  true));
    }
  }

  private static void insertRows(Schema schema) {
    schema
        .getTable("Clinics")
        .insert(
            row("country", "nl", "town", "a", "climate", "mild"),
            row("country", "be", "town", "b", "climate", "wet"));
    schema
        .getTable("Persons")
        .insert(
            row(
                "code",
                "p1",
                "sex",
                "woman",
                "nicknames",
                "ann,annie",
                "height",
                170,
                "joined",
                "2020-01-01",
                "waited",
                "P3Y",
                "active",
                true,
                "homes.country",
                "nl",
                "homes.town",
                "a"),
            row(
                "code",
                "p2",
                "sex",
                "man",
                "nicknames",
                "bo",
                "height",
                180,
                "joined",
                "2021-01-01",
                "active",
                false,
                "homes.country",
                "be",
                "homes.town",
                "b",
                "guardian",
                "p1"),
            row("code", "p3", "homes.country", "nl,be", "homes.town", "a,b"),
            row("code", "p4"));
    schema
        .getTable("Special visits")
        .insert(
            row("nr", "v1", "person", "p1", "ward", "A"),
            row("nr", "v2", "person", "p1", "ward", "B"),
            row("nr", "v4", "person", "p3"));
    schema.getTable("Visits").insert(row("nr", "v3", "person", "p2"));
    schema
        .getTable("Findings")
        .insert(
            row("nr", "f1", "visit", "v1", "illness", "flu", "signs", "cough", "age", 10),
            row("nr", "f2", "visit", "v2", "illness", "cold", "signs", "fever,cough", "age", 30),
            row("nr", "f3", "visit", "v4", "illness", "flu"),
            row("nr", "f4", "visit", "v4"));
    schema
        .getTable("Tubes")
        .insert(
            row("label", "t1", "donors", "p1", "material", "serum"),
            row("label", "t2", "donors", "p1", "material", "tissue"),
            row("label", "t3", "donors", "p1,p2", "material", "tissue"),
            row("label", "t4", "donors", "p3", "material", "serum"),
            row("label", "t5", "donors", "p2"));
  }

  @BeforeEach
  void mapSchema() {
    configure(SCHEMA, MAPPING);
  }

  private static void assertTotals(Object query, int subjects, int tubes) {
    assertEquals(
        Map.of("subject", subjects, "tube", tubes), answer(SCHEMA, viewer, query).get("totals"));
  }

  @Test
  void countsEveryColumnKindUnderTheNamesOfTheSchema() {
    assertEquals(
        Map.of(
            "stratifiers",
            Map.of(
                "sex", Map.of("F", 1, "M", 1, "unknown", 2),
                "illness", Map.of("airway", 2, "none", 2),
                "sign", Map.of("first", 1, "fever", 1),
                "material", Map.of("blood", 2, "tissue", 2, "unlabelled", 1)),
            "totals",
            Map.of("subject", 4, "tube", 5)),
        answer(SCHEMA, viewer, or()));
  }

  @ParameterizedTest
  @CsvSource({
    "sex, F, 1, 3",
    "illness, airway, 2, 4",
    "illness, cold, 1, 3",
    "sign, fever, 1, 3",
    "sign, second, 1, 3",
    "finding_age, 30, 1, 3",
    "ward, B, 1, 3",
    "nickname, annie, 1, 3",
    "height, 180, 1, 2",
    "joined, 2020-01-01, 1, 3",
    "active, true, 1, 3",
    "climate, mild, 2, 4",
    "guardian, p1, 1, 2",
    "guardian_sex, woman, 1, 2",
    "material, blood, 2, 2",
    "material, unlabelled, 1, 1"
  })
  void filtersOnEveryColumnKind(String key, String value, int subjects, int tubes) {
    assertTotals(is(key, value), subjects, tubes);
  }

  @Test
  void keyColumnOfATableWithSubclassesIsOneColumn() {
    configure(SCHEMA, "subject: { table: Persons, filters: { visit: { path: visits.nr } } }");
    assertEquals(Map.of("subject", 1), answer(SCHEMA, viewer, is("visit", "v3")).get("totals"));
  }

  @Test
  void periodColumnFiltersOnARangeOfYears() {
    assertTotals(between("waited", 3, 3), 1, 3);
    assertTotals(between("waited", 4, null), 0, 0);
  }

  @Test
  void codeThatListsNullMatchesRowsWithoutAValue() {
    assertTotals(is("sex", "unknown"), 2, 1);
    assertTotals(is("sex", List.of("unknown", "F")), 3, 4);
  }

  @Test
  void valuesOfOneCodeInAnOntologyColumnCountOnce() {
    configure(
        SCHEMA,
        """
        subject:
          table: Persons
          stratifiers:
            kind: { path: visits.findings.illness.code }
            named: { path: visits.findings.illness.code, values: { lungs: airway, none: [null] } }
        """);
    assertEquals(
        Map.of("kind", Map.of("airway", 2), "named", Map.of("lungs", 2, "none", 2)),
        answer(SCHEMA, viewer, or()).get("stratifiers"));
  }

  @Test
  void termWithoutACodeIsNotInAStratifierOfCodes() {
    configure(
        SCHEMA,
        "subject: { table: Persons, stratifiers: { kind: { path: visits.findings.signs.code } } }");
    assertEquals(Map.of("kind", Map.of("R05", 1)), answer(SCHEMA, viewer, or()).get("stratifiers"));
  }

  @Test
  void otherSubtablesOfTheSampleTableDoNotCountAsSamples() {
    configure(
        SCHEMA_MATERIALS,
        """
        patient:
          table: People
        specimen:
          table: Vials
          patient: person
          filters:
            storage: { path: storage, values: { unknown: [null] } }
            remark: { path: remark }
        """);
    assertEquals(
        Map.of("patient", 1, "specimen", 1),
        answer(SCHEMA_MATERIALS, viewer, is("storage", "unknown")).get("totals"));
    assertEquals(
        Map.of("patient", 1, "specimen", 1),
        answer(SCHEMA_MATERIALS, viewer, is("remark", "seen")).get("totals"));
  }

  /** The refback of a person leads to all materials: a vial, or an image that is not a sample */
  private static void createMaterials() {
    Schema schema = database.dropCreateSchema(SCHEMA_MATERIALS);
    schema.create(table("People", column("id").setPkey()));
    schema.create(table("Staff").setInheritName("People"));
    schema.create(
        table(
            "Materials",
            column("id").setPkey(),
            column("remark"),
            column("person").setType(REF).setRefTable("People")));
    schema.create(table("Vials", column("storage")).setInheritName("Materials"));
    schema.create(table("Images", column("format")).setInheritName("Materials"));
    schema
        .getTable("People")
        .getMetadata()
        .add(column("materials").setType(REFBACK).setRefTable("Materials").setRefBack("person"));
    schema.getTable("People").insert(row("id", "vial"), row("id", "image"));
    schema.getTable("Vials").insert(row("id", "v1", "person", "vial", "remark", "seen"));
    schema.getTable("Images").insert(row("id", "i1", "person", "image", "remark", "seen"));
    schema.addMember(new Username(VIEWER), Privileges.VIEWER.toString());
  }

  @Test
  void patientColumnThatPointsToAParentOfThePatientTableIsRefused() {
    configure(SCHEMA_MATERIALS, "a: { table: Staff }\nb: { table: Vials, patient: person }");
    assertRefused(post(SCHEMA_MATERIALS, viewer, json(or())), 500, "b", "person", "Staff");
  }

  @Test
  void twoCriteriaOnOnePathMayMatchDifferentRows() {
    assertTotals(and(is("illness", "flu"), is("finding_age", "30")), 1, 3);
    assertTotals(and(is("illness", "flu"), is("illness", "cold")), 1, 3);
  }

  @Test
  void orOnOneKeyIsMergedAndAndOnOneKeyIsNot() {
    assertTotals(or(is("sex", "F"), is("sex", "unknown")), 3, 4);
    assertTotals(and(is("sex", "F"), is("sex", "M")), 0, 1);
  }

  private static void createSubclassAfterGrants() {
    Schema late = database.dropCreateSchema(SCHEMA_LATE_SUBCLASS);
    late.create(table("Persons", column("id").setPkey()));
    late.create(
        table(
            "Visits",
            column("id").setPkey(),
            column("person").setType(REF).setRefTable("Persons")));
    late.getTable("Persons")
        .getMetadata()
        .add(column("visits").setType(REFBACK).setRefTable("Visits").setRefBack("person"));
    addUser(PARENT_GRANTS);
    late.createRole(PARENT_GRANTS);
    for (String table : List.of("Persons", "Visits")) {
      late.grant(PARENT_GRANTS, new TablePermission(table).select(true));
    }
    late.addMember(new Username(PARENT_GRANTS), Privileges.RANGE.toString());
    late.addMember(new Username(PARENT_GRANTS), PARENT_GRANTS);
    late.create(table("Special visits", column("ward").setType(BOOL)).setInheritName("Visits"));
    late.getTable("Persons").insert(row("id", "p1"));
    late.getTable("Special visits").insert(row("id", "v1", "person", "p1", "ward", true));
  }

  @Test
  void tableThatDeclaresAColumnOfAPathLowersTheLevel() {
    configure(
        SCHEMA_LATE_SUBCLASS,
        """
        subject:
          table: Persons
          filters:
            ward: { path: visits.ward }
        """);
    String session = signIn(PARENT_GRANTS);
    assertEquals(Map.of("subject", 1), answer(SCHEMA_LATE_SUBCLASS, session, or()).get("totals"));
    assertEquals(
        Map.of("subject", 10),
        answer(SCHEMA_LATE_SUBCLASS, session, is("ward", "true")).get("totals"));
  }

  @Test
  void databaseFailureThatIsNoTimeOutDoesNotSayItTookTooLong() {
    Response response = post(SCHEMA, viewer, json(is("joined", "+999999999-01-01")));
    assertRefused(response, 500, "could not count");
    assertFalse(response.asString().contains("too long"), response.asString());
    assertFalse(response.asString().toLowerCase().contains("select"), response.asString());
  }

  @Test
  void valueWithANulCharacterIsRefused() {
    assertRefused(post(SCHEMA, viewer, json(is("nickname", "an\u0000n"))), 400, "nickname", "NUL");
  }

  @Test
  void blocksFilterEachOtherAcrossAnArrayOfPatients() {
    assertTotals(and(is("sex", "M"), is("material", "tissue")), 1, 1);
    assertTotals(is("sex", List.of("F", "M")), 2, 4);
  }

  @Test
  void tableOnAStratifierPathHidesTheValuesOfFewPatientsAndNotTheExactTotals() {
    Map<String, Object> answer = answer(SCHEMA, signIn(BLOCKS_ONLY), or());
    assertEquals(Map.of("subject", 4, "tube", 5), answer.get("totals"));
    assertEquals(
        Map.of("sex", Map.of(), "illness", Map.of(), "sign", Map.of(), "material", Map.of()),
        answer.get("stratifiers"));
  }

  @Test
  void datesCountPerYearAndNumbersPerNumber() {
    configure(
        SCHEMA,
        """
        subject:
          table: Persons
          stratifiers:
            joined: { path: joined }
            height: { path: height }
            active: { path: active }
        """);
    assertEquals(
        Map.of(
            "joined", Map.of("2020-01-01,2021-01-01", 1, "2021-01-01,2022-01-01", 1),
            "height", Map.of("170", 1, "180", 1),
            "active", Map.of("true", 1, "false", 1)),
        answer(SCHEMA, viewer, or()).get("stratifiers"));
  }

  @Test
  void tableOnAFilterPathLowersTheLevelOfTheWholeAnswer() {
    configure(
        SCHEMA,
        """
        subject:
          table: Persons
          filters:
            illness: { path: visits.findings.illness }
        tube:
          table: Tubes
          patient: donors
        """);
    String session = signIn(BLOCKS_ONLY);
    assertEquals(Map.of("subject", 4, "tube", 5), answer(SCHEMA, session, or()).get("totals"));
    assertEquals(
        Map.of("subject", 10, "tube", 10),
        answer(SCHEMA, session, is("illness", "flu")).get("totals"));
  }

  @Test
  void callerWithoutRoleOnTheOntologySchemaLearnsWhichSchema() {
    assertRefused(post(SCHEMA, signIn(WITHOUT_TERMS), json(or())), 403, TERMS_SCHEMA);
  }

  @Test
  void positionColumnInAnOntologySchemaNamesThatSchemaToACallerWithoutRole() {
    configure(
        SCHEMA,
        "subject: { table: Persons, filters: { x: { path: guardian, type: position, columns: "
            + "{ build: code, chromosome: sex, start: height, stop: height, ref: code, alt: code } } } }");
    assertRefused(post(SCHEMA, signIn(WITHOUT_TERMS), json(is("x", "1:1"))), 403, TERMS_SCHEMA);
  }

  @Test
  void callerWithOnlyTableGrantsGetsAnAnswerForThoseTablesAndIsRefusedForOthers() {
    String session = signIn(SELECT_ONLY);
    assertRefused(post(SCHEMA, session, json(or())), 403, "Range");
    configure(SCHEMA, "subject: { table: Persons }\ntube: { table: Tubes, patient: donors }");
    assertEquals(Map.of("subject", 4, "tube", 5), answer(SCHEMA, session, or()).get("totals"));
  }

  @Test
  void patientKeyThatStartsWithATwoPartReferenceStillGivesValues() {
    configure(SCHEMA, "subject: { table: Enrolments, stratifiers: { seen: { path: seen } } }");
    assertEquals(
        Map.of("seen", Map.of("true", 20)),
        answer(SCHEMA, signIn(BLOCKS_ONLY), or()).get("stratifiers"));
  }

  @ParameterizedTest
  @CsvSource({"height, tall", "joined, soon", "active, maybe", "finding_age, old"})
  void valueOfTheWrongTypeIsRefused(String key, String value) {
    assertRefused(post(SCHEMA, viewer, json(is(key, value))), 400, key, value);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"operand\":\"NOT\",\"children\":[]} | NOT",
        "{\"operand\":\"XOR\",\"children\":[]} | XOR",
        "{\"operand\":\"AND\"} | children",
        "{\"key\":\"shoe size\",\"type\":\"EQUALS\",\"value\":\"1\"} | shoe size",
        "{\"key\":\"sex\",\"type\":\"LIKE\",\"value\":\"F\"} | LIKE",
        "{\"key\":\"height\",\"type\":\"BETWEEN\",\"value\":{\"min\":1}} | BETWEEN",
        "{\"key\":\"sex\",\"type\":\"EQUALS\",\"value\":1} | sex",
        "{\"key\":\"sex\",\"type\":\"EQUALS\",\"value\":[]} | sex",
        "{\"key\":\"sex\",\"type\":\"EQUALS\",\"value\":[1]} | sex",
        "{\"key\":\"sex\",\"type\":\"EQUALS\"} | sex",
        "{\"type\":\"EQUALS\",\"value\":\"F\"} | key",
        "{\"ast\":[]} | key",
        "not json | JSON",
        "{\"operand\":\"OR\",\"children\":[],\"key\":\"sex\",\"type\":\"EQUALS\",\"value\":\"F\"} | key",
        "{\"operand\":\"OR\",\"children\":[]} {\"key\":\"sex\"} | JSON",
        "{\"operand\":\"OR\",\"children\":[]} x | JSON"
      })
  void unsupportedQueryIsRefusedWithTheNameOfThePart(String body, String named) {
    assertRefused(post(SCHEMA, viewer, body), 400, named);
  }

  @Test
  void schemaWithoutMappingIsNotFound() {
    assertRefused(post(UNMAPPED, viewer, json(or())), 404, "lens_config");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "subject: { table: Nobody } | subject | Nobody",
        "subject: { table: Persons, filters: { x: { path: shoe } } } | x | shoe",
        "subject: { table: Persons, stratifiers: { x: { path: visits.shoe } } } | x | visits.shoe",
        "subject: { table: Persons, filters: { x: { path: height.size } } } | x | height.size",
        "subject: { table: Persons, filters: { x: { path: visits } } } | x | visits",
        "subject: { table: Persons, filters: { x: { path: homes } } } | x | homes",
        "subject: { table: Persons, filters: { x: { } } } | x | path",
        "subject: { table: Persons, filters: { x: { path: sex, values: { y: [] } } } } | x | y",
        "a: { table: Persons }\\nb: { table: Tubes } | patient | one",
        "a: { table: Tubes, patient: donors } | patient | one",
        "a: { table: Persons }\\nb: { table: Tubes, patient: material } | b | material",
        "a: { table: Persons, filters: { x: { path: sex } } }\\nb: { table: Tubes, patient: donors, filters: { x: { path: material } } } | x | twice",
        "subject: { table: Persons, filters: { x: } } | x | path",
        "subject: { table: Persons, stratifiers: { x: } } | x | path",
        "subject: { table: Persons, shoe: 1 } | lens_config | shoe",
        "'- [' | lens_config | read",
        "subject: 5 | lens_config | subject",
        "subject: { table: Persons, filters: { x: { path: sex, values: 5 } } } | lens_config | values",
        "subject: { table: Persons, filters: { x: { path: sex }, x: { path: height } } } | Duplicate | x",
        "subject: { table: Persons, filters: { x: { path: . } } } | x | path '.'",
        "subject: { table: Persons, filters: { x: { path: visits.remark } } } | x | visits.remark",
        "subject: { table: Persons, stratifiers: { x: { path: visits.remark } } } | x | visits.remark",
        "subject: { table: Persons, filters: { x: { path: height, type: shoe } } } | x | shoe",
        "subject: { table: Persons, filters: { x: { path: height, type: age } } } | x | date",
        "subject: { table: Persons, filters: { x: { path: height, type: position } } } | x | columns",
        "subject: { table: Persons, filters: { x: { path: joined, columns: { ref: code } } } } | x | columns",
        "subject: { table: Persons, stratifiers: { x: { path: joined, groupSize: 10 } } } | x | groupSize",
        "subject: { table: Persons, stratifiers: { x: { path: waited, groupSize: 0 } } } | x | groupSize",
        "subject: { table: Persons, stratifiers: { x: { path: joined, type: age, groupSize: -5 } } } | x | groupSize",
        "subject: { table: Persons, filters: { x: { path: height, type: position, columns: { build: ward, chromosome: ward, start: nr, stop: nr, ref: ward, alt: ward } } } } | x | height",
        "subject: { table: Persons, filters: { x: { path: guardian, type: position, columns: { build: code, chromosome: code, start: height, stop: height, ref: code, alt: shoe } } } } | x | shoe",
        "subject: { table: Persons, filters: { x: { path: guardian, type: position, columns: { build: code, chromosome: code, start: code, stop: height, ref: code, alt: code } } } } | x | code",
        "subject: { table: Persons, filters: { x: { path: guardian, type: position, columns: { build: code, chromosome: code, start: height, stop: height, ref: code } } } } | x | alt",
        "subject: { table: Persons, stratifiers: { x: { path: guardian, type: position, columns: { build: code, chromosome: code, start: height, stop: height, ref: code, alt: code } } } } | x | stratifier",
        "subject: { table: Persons, stratifiers: { x: { path: waited, groupSize: 2.5 } } } | lens_config | groupSize",
        "subject: { table: Persons, stratifiers: { x: { path: visits.ward } } } | x | visits.ward",
        "subject: { table: Persons, filters: { x: { path: visits.ward, values: { y: [null] } } } } | x | null",
        "a: { table: Clinics }\\nb: { table: Enrolments, patient: clinic, filters: { x: { path: nr } } } | Clinics | refback"
      })
  void wrongMappingNamesWhatIsWrong(String mapping, String key, String named) {
    configure(SCHEMA, mapping.replace("\\n", "\n"));
    Response response = post(SCHEMA, viewer, json(or()));
    assertRefused(response, 500, key, named);
    assertFalse(response.asString().contains("org.molgenis"), response.asString());
    assertFalse(response.asString().contains("java."), response.asString());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Persons\"; DROP TABLE \"Persons\"; --", "x' OR '1'='1"})
  void sqlInAMappingIsOnlyText(String text) {
    String yamlText = "'" + text.replace("'", "''") + "'";
    configure(SCHEMA, "subject: { table: " + yamlText + " }");
    assertRefused(post(SCHEMA, viewer, json(or())), 500, "unknown table");
    configure(SCHEMA, "subject: { table: Persons, filters: { x: { path: " + yamlText + " } } }");
    assertRefused(post(SCHEMA, viewer, json(or())), 500, "unknown column");
    configure(
        SCHEMA,
        "subject: { table: Persons, filters: { x: { path: sex, type: " + yamlText + " } } }");
    assertRefused(post(SCHEMA, viewer, json(or())), 500, "unknown type");
    configure(
        SCHEMA,
        "subject: { table: Persons, filters: { x: { path: guardian, type: position, columns: "
            + "{ build: code, chromosome: "
            + yamlText
            + ", start: height, stop: height, ref: code, alt: code } } } }");
    assertRefused(post(SCHEMA, viewer, json(or())), 500, "unknown column");
    configure(
        SCHEMA,
        "subject: { table: Persons, filters: { x: { path: sex, values: { y: "
            + yamlText
            + " } } }, stratifiers: { x: { path: sex, values: { "
            + yamlText
            + ": woman } } } }");
    Response response = post(SCHEMA, viewer, json(is("x", "y")));
    assertEquals(200, response.statusCode(), response.asString());
    assertEquals(0, response.jsonPath().getInt("totals.subject"));
    Map<?, ?> stratifiers = (Map<?, ?>) answer(SCHEMA, viewer, is("x", "woman")).get("stratifiers");
    assertEquals(Map.of(text, 1), stratifiers.get("x"));
  }
}
