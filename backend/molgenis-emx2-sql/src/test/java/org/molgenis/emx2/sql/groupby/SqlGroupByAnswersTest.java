package org.molgenis.emx2.sql.groupby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.BOOL_ARRAY;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.DATE_ARRAY;
import static org.molgenis.emx2.ColumnType.DECIMAL;
import static org.molgenis.emx2.ColumnType.ENUM;
import static org.molgenis.emx2.ColumnType.ENUM_ARRAY;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.ONTOLOGY;
import static org.molgenis.emx2.ColumnType.ONTOLOGY_ARRAY;
import static org.molgenis.emx2.ColumnType.REF;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.ColumnType.REF_ARRAY;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.Operator.IS_NULL;
import static org.molgenis.emx2.Operator.LIKE;
import static org.molgenis.emx2.Operator.MATCH_ANY_INCLUDING_CHILDREN;
import static org.molgenis.emx2.Operator.NOT_EQUALS;
import static org.molgenis.emx2.Row.row;
import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.TableMetadata.table;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.molgenis.emx2.Constants;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.sql.TestDatabaseFactory;

/**
 * Each grouped count must give the stored answer in {@code group-by-answers.tsv}. That file has one
 * line per answer: its key, a tab, the JSON. An earlier engine, with other SQL, gave these answers.
 * A changed line in that file is a changed answer of the grouped count.
 */
class SqlGroupByAnswersTest {

  private static final String STORED_ANSWERS = "group-by-answers.tsv";
  private static final String BASE = SqlGroupByAnswersTest.class.getSimpleName();
  private static final String CLINIC = BASE + "_clinic";
  private static final String KEYS = BASE + "_keys";
  private static final String VARIABLES = BASE + "_variables";
  private static final String COMPOSITE = BASE + "_composite";
  private static final String SHARED = BASE + "_shared";
  private static final String CHILDLESS = BASE + "_childless";
  private static final String COUNT = "_count";
  private static final String SUM = "_sum";
  private static final String AVG = "_avg";
  private static final String ID = "id";
  private static final String NAME = "name";
  private static final String PATIENTS = "Patients";
  private static final String PERSONS = "Persons";
  private static final String SAMPLES = "samples";
  private static final String SAMPLES_TABLE = "Samples";
  private static final String TYPES = "Types";
  private static final String TYPE = "type";
  private static final String ALIVE = "alive";
  private static final String WARD = "ward";
  private static final String WEIGHT = "weight";
  private static final String ALIQUOTS = "aliquots";
  private static final String FROZEN = "frozen";
  private static final String PARTICIPANTS = "Participants";
  private static final String PARTICIPANT = "participant";
  private static final String RECORDS = "records";
  private static final String RECORDS_TABLE = "Records";
  private static final String INSTRUMENT = "instrument";
  private static final String INSTRUMENTS = "Instruments";
  private static final String VARIABLES_TABLE = "Variables";
  private static final String FEMALE = "female";
  private static final String EVENT = "event";
  private static final String PHASE = "phase";
  private static final String STAGE = "stage";
  private static final String PHASES = "Phases";
  private static final String TUMOUR = "tumour";
  private static final String NORMAL = "normal";
  private static final String PATIENT = "patient";
  private static final String RESOURCE = "resource";
  private static final String INSTRUMENT_NAME = "instrument.name";
  private static final String INSTRUMENT_RESOURCE = "instrument.resource";
  private static final String COLLECTED = "collected";
  private static final String MARKS = "marks";
  private static final String TAGS = "tags";
  private static final String CHILDREN = "children";
  private static final String AGE = "age";
  private static final String PERSON = "person";
  private static final String SAMPLE = "sample";
  private static final String MALIGNANT = "malignant";
  private static final String LABELS = "labels";
  private static final String VARIABLES_LIST = "variables";
  private static final String DISEASES_TABLE = "Diseases";
  private static final String DISEASE = "disease";
  private static final String DISEASES = "diseases";
  private static final String DX = "dx";
  private static final String DXS = "dxs";
  private static final String SEEN = "seen";
  private static final String RECEIVED = "received";
  private static final String GRADE = "grade";
  private static final String GRADES = "grades";
  private static final String VISITS = "visits";
  private static final String TAKENS = "takens";
  private static final String LOW = "low";
  private static final String HIGH = "high";

  private static final Map<String, String> STORED = loadStored();

  private static Database database;

  static String stored(String key) {
    assertTrue(STORED.containsKey(key), key);
    return STORED.get(key);
  }

  private static Map<String, String> loadStored() {
    Map<String, String> answers = new LinkedHashMap<>();
    try (InputStream in = SqlGroupByAnswersTest.class.getResourceAsStream(STORED_ANSWERS);
        BufferedReader reader =
            new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      for (String line = reader.readLine(); line != null; line = reader.readLine()) {
        int tab = line.indexOf('\t');
        answers.put(line.substring(0, tab), line.substring(tab + 1));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return answers;
  }

  /** One grouped count: its schema, base table, and how it is selected. */
  private record Case(String name, String schema, String baseTable, UnaryOperator<Query> build) {
    @Override
    public String toString() {
      return name;
    }
  }

  @BeforeAll
  static void setup() {
    database = TestDatabaseFactory.getTestDatabase();
    database.becomeAdmin();
    createClinic();
    createKeys();
    createVariables();
    createComposite();
    createShared();
    createChildless();
  }

  private static void createChildless() {
    database.dropSchemaIfExists(CHILDLESS);
    Schema schema = database.createSchema(CHILDLESS);
    schema.create(
        table(PATIENTS, column(ID).setPkey(), column(ALIVE).setType(BOOL)),
        table(
            SAMPLES_TABLE, column(ID).setPkey(), column(PERSON).setType(REF).setRefTable(PATIENTS)),
        table(
            "Aliquots",
            column(ID).setPkey(),
            column(SAMPLE).setType(REF).setRefTable(SAMPLES_TABLE),
            column(FROZEN).setType(BOOL)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable(SAMPLES_TABLE).setRefBack(PERSON));
    schema
        .getTable(SAMPLES_TABLE)
        .getMetadata()
        .add(column(ALIQUOTS).setType(REFBACK).setRefTable("Aliquots").setRefBack(SAMPLE));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", ALIVE, true), row(ID, "P2", ALIVE, true), row(ID, "P3", ALIVE, false));
    schema
        .getTable(SAMPLES_TABLE)
        .insert(
            row(ID, "s1", PERSON, "P1"),
            row(ID, "s2", PERSON, "P1"),
            row(ID, "s3", PERSON, "P1"),
            row(ID, "s4", PERSON, "P2"),
            row(ID, "s5", PERSON, "P2"));
    schema
        .getTable("Aliquots")
        .insert(
            row(ID, "a1", SAMPLE, "s1", FROZEN, true), row(ID, "a2", SAMPLE, "s1", FROZEN, true));
  }

  private static void createClinic() {
    database.dropSchemaIfExists(CLINIC);
    Schema schema = database.createSchema(CLINIC);
    schema.create(
        table(TYPES, column(NAME).setPkey(), column(MALIGNANT).setType(BOOL)),
        table("Wards", column(NAME).setPkey()),
        table(DISEASES_TABLE).setTableType(TableType.ONTOLOGIES),
        table(PERSONS, column(ID).setPkey()),
        table(
                PATIENTS,
                column(ALIVE).setType(BOOL),
                column(AGE).setType(INT).setGroupBreaks("18", "35"),
                column(DISEASE).setType(ONTOLOGY).setRefTable(DISEASES_TABLE),
                column(DISEASES).setType(ONTOLOGY_ARRAY).setRefTable(DISEASES_TABLE),
                column(WARD).setType(REF).setRefTable("Wards"),
                column(TAGS).setType(REF_ARRAY).setRefTable(TYPES),
                column("flags").setType(BOOL_ARRAY),
                column(GRADE).setType(ENUM).setAllowedValues(LOW, HIGH),
                column(GRADES).setType(ENUM_ARRAY).setAllowedValues(LOW, HIGH),
                column(VISITS).setType(DATE_ARRAY).setGroupBreaks("2020-01-01"))
            .setInheritName(PERSONS),
        table(
            SAMPLES_TABLE,
            column(ID).setPkey(),
            column(PERSON).setType(REF).setRefTable(PERSONS),
            column(TYPE).setType(REF).setRefTable(TYPES),
            column(WEIGHT).setType(INT),
            column("score").setType(DECIMAL),
            column(MARKS).setType(BOOL_ARRAY),
            column(COLLECTED).setType(DATE),
            column(SEEN).setType(DATE).setGroupBreaks("2020-04-01", "2021-03-01"),
            column(RECEIVED).setType(DATE).setGroupBreaks("2 years"),
            column(DX).setType(ONTOLOGY).setRefTable(DISEASES_TABLE),
            column(DXS).setType(ONTOLOGY_ARRAY).setRefTable(DISEASES_TABLE),
            column(LABELS).setType(REF_ARRAY).setRefTable(TYPES),
            column(GRADE).setType(ENUM).setAllowedValues(LOW, HIGH),
            column(GRADES).setType(ENUM_ARRAY).setAllowedValues(LOW, HIGH),
            column(TAKENS).setType(DATE_ARRAY).setGroupBreaks("2020-01-01")));
    schema.create(
        table(
            "Aliquots",
            column(ID).setPkey(),
            column(SAMPLE).setType(REF).setRefTable(SAMPLES_TABLE),
            column(FROZEN).setType(BOOL)));
    schema
        .getTable(PERSONS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable(SAMPLES_TABLE).setRefBack(PERSON));
    schema
        .getTable(SAMPLES_TABLE)
        .getMetadata()
        .add(column(ALIQUOTS).setType(REFBACK).setRefTable("Aliquots").setRefBack(SAMPLE));
    schema
        .getTable(TYPES)
        .insert(
            row(NAME, TUMOUR, MALIGNANT, true),
            row(NAME, NORMAL, MALIGNANT, false),
            row(NAME, "ancestorOnly", MALIGNANT, true),
            row(NAME, "orphanOnly", MALIGNANT, false));
    schema.getTable("Wards").insert(row(NAME, "w1"), row(NAME, "w2"));
    schema
        .getTable(DISEASES_TABLE)
        .insert(row(NAME, "cardio"), row(NAME, "diabetes"), row(NAME, "tumour"));
    schema
        .getTable(DISEASES_TABLE)
        .insert(row(NAME, "heart", "parent", "cardio"), row(NAME, "vessel", "parent", "cardio"));
    schema
        .getTable(DISEASES_TABLE)
        .insert(
            row(NAME, "arrhythmia", "parent", "heart"),
            row(NAME, "hypertension", "parent", "heart"));
    schema.getTable(PERSONS).insert(row(ID, "A"));
    schema
        .getTable(PATIENTS)
        .insert(
            row(
                ID,
                "P1",
                ALIVE,
                true,
                AGE,
                10,
                WARD,
                "w1",
                TAGS,
                "tumour,tumour",
                "flags",
                "true,true"),
            row(
                ID,
                "P2",
                ALIVE,
                true,
                AGE,
                20,
                WARD,
                "w1",
                TAGS,
                "tumour,normal",
                "flags",
                "true,false"),
            row(ID, "P3", ALIVE, false, AGE, 30, WARD, "w2"),
            row(ID, "P4", AGE, 40),
            row(ID, "P5", ALIVE, false, AGE, 50, WARD, "w2", TAGS, "normal"));
    schema
        .getTable(SAMPLES_TABLE)
        .insert(
            row(
                ID,
                "s1",
                PERSON,
                "P1",
                TYPE,
                TUMOUR,
                WEIGHT,
                5,
                "score",
                1.5,
                MARKS,
                "true,true",
                COLLECTED,
                "2020-03-01",
                LABELS,
                "tumour,tumour"),
            row(
                ID,
                "s2",
                PERSON,
                "P1",
                TYPE,
                NORMAL,
                WEIGHT,
                5,
                "score",
                2.5,
                MARKS,
                "true,false",
                COLLECTED,
                "2020-05-01",
                LABELS,
                "tumour,normal"),
            row(
                ID,
                "s3",
                PERSON,
                "P2",
                TYPE,
                TUMOUR,
                WEIGHT,
                7,
                "score",
                2.0,
                MARKS,
                "false",
                COLLECTED,
                "2021-01-01",
                LABELS,
                "normal"),
            row(ID, "s4", PERSON, "P2", TYPE, TUMOUR),
            row(
                ID,
                "s5",
                PERSON,
                "P3",
                WEIGHT,
                3,
                MARKS,
                "true",
                COLLECTED,
                "2021-06-01",
                LABELS,
                "tumour"),
            row(ID, "sA", PERSON, "A", TYPE, "ancestorOnly", WEIGHT, 1),
            row(ID, "sO1", TYPE, "orphanOnly", WEIGHT, 2, MARKS, "true"),
            row(ID, "sO2", TYPE, TUMOUR));
    schema
        .getTable("Aliquots")
        .insert(
            row(ID, "a1", SAMPLE, "s1", FROZEN, true),
            row(ID, "a2", SAMPLE, "s1", FROZEN, false),
            row(ID, "a3", SAMPLE, "s3", FROZEN, true),
            row(ID, "a4", SAMPLE, "s2"),
            row(ID, "a5", FROZEN, true),
            row(ID, "a6", SAMPLE, "sA", FROZEN, false));
    addDiagnosesAndDates(schema);
    addEnumsAndVisits(schema);
  }

  private static void addEnumsAndVisits(Schema schema) {
    schema
        .getTable(PATIENTS)
        .update(
            row(ID, "P1", GRADE, LOW, GRADES, "low,low", VISITS, "2019-01-01,2019-06-01"),
            row(ID, "P2", GRADE, HIGH, GRADES, "low,high", VISITS, "2019-03-01,2021-01-01"),
            row(ID, "P3", GRADE, LOW),
            row(ID, "P5", GRADE, HIGH, GRADES, HIGH, VISITS, "2022-01-01"));
    schema
        .getTable(SAMPLES_TABLE)
        .update(
            row(ID, "s1", GRADE, LOW, GRADES, "low,low", TAKENS, "2020-02-01,2020-06-01"),
            row(ID, "s2", GRADE, HIGH, GRADES, "high,low", TAKENS, "2021-03-01"),
            row(ID, "s3", GRADE, LOW),
            row(ID, "s5", GRADES, HIGH));
  }

  private static void addDiagnosesAndDates(Schema schema) {
    schema
        .getTable(PATIENTS)
        .update(
            row(ID, "P1", DISEASE, "arrhythmia", DISEASES, "arrhythmia,hypertension"),
            row(ID, "P2", DISEASE, "cardio", DISEASES, "cardio,vessel"),
            row(ID, "P3", DISEASE, "vessel", DISEASES, "diabetes"),
            row(ID, "P5", DISEASE, "hypertension"));
    schema
        .getTable(SAMPLES_TABLE)
        .update(
            row(ID, "s1", DX, "arrhythmia", DXS, "arrhythmia,heart", SEEN, "2020-03-01"),
            row(ID, "s2", DX, "hypertension", DXS, "vessel,diabetes", SEEN, "2020-04-01"),
            row(ID, "s3", DX, "cardio", DXS, "cardio", SEEN, "2021-03-01"),
            row(ID, "s5", DX, "diabetes", SEEN, "2022-01-01"),
            row(ID, "sA", DXS, "tumour"));
    schema
        .getTable(SAMPLES_TABLE)
        .update(
            row(ID, "s1", RECEIVED, "2020-12-31"),
            row(ID, "s2", RECEIVED, "2021-01-01"),
            row(ID, "s3", RECEIVED, "2023-06-01"));
  }

  private static void createKeys() {
    database.dropSchemaIfExists(KEYS);
    Schema schema = database.createSchema(KEYS);
    schema.create(
        table(TYPES, column(NAME).setPkey()),
        table(
            PATIENTS,
            column(ID).setPkey(),
            column(ALIVE).setType(BOOL),
            column("parent").setType(REF).setRefTable(PATIENTS)));
    schema.create(
        table(
            SAMPLES_TABLE,
            column(PATIENT).setType(REF).setRefTable(PATIENTS).setPkey(),
            column("nr").setType(INT).setPkey(),
            column(TYPE).setType(REF).setRefTable(TYPES),
            column(WEIGHT).setType(INT)));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(SAMPLES).setType(REFBACK).setRefTable(SAMPLES_TABLE).setRefBack(PATIENT));
    schema
        .getTable(PATIENTS)
        .getMetadata()
        .add(column(CHILDREN).setType(REFBACK).setRefTable(PATIENTS).setRefBack("parent"));
    schema.getTable(TYPES).insert(row(NAME, TUMOUR), row(NAME, NORMAL));
    schema
        .getTable(PATIENTS)
        .insert(
            row(ID, "P1", ALIVE, true),
            row(ID, "P2", ALIVE, true),
            row(ID, "P3", ALIVE, false),
            row(ID, "P4", ALIVE, false, "parent", "P1"));
    schema
        .getTable(SAMPLES_TABLE)
        .insert(
            row(PATIENT, "P1", "nr", 1, TYPE, TUMOUR, WEIGHT, 5),
            row(PATIENT, "P1", "nr", 2, TYPE, NORMAL, WEIGHT, 5),
            row(PATIENT, "P2", "nr", 1, TYPE, TUMOUR, WEIGHT, 5),
            row(PATIENT, "P2", "nr", 2, TYPE, TUMOUR, WEIGHT, 5),
            row(PATIENT, "P4", "nr", 1, TYPE, NORMAL, WEIGHT, 7));
  }

  private static void createVariables() {
    database.dropSchemaIfExists(VARIABLES);
    Schema schema = database.createSchema(VARIABLES);
    schema.create(
        table(INSTRUMENTS, column(NAME).setPkey()),
        table(PHASES).setTableType(TableType.ONTOLOGIES),
        table(
            VARIABLES_TABLE,
            column(NAME).setPkey(),
            column(INSTRUMENTS).setType(REF_ARRAY).setRefTable(INSTRUMENTS)),
        table(
            PARTICIPANTS,
            column(ID).setPkey(),
            column(FEMALE).setType(BOOL),
            column(AGE).setType(INT)),
        table(
            RECORDS_TABLE,
            column(ID).setPkey(),
            column(PARTICIPANT).setType(REF).setRefTable(PARTICIPANTS),
            column(INSTRUMENT).setType(REF).setRefTable(INSTRUMENTS),
            column(PHASE).setType(ONTOLOGY).setRefTable(PHASES).setRequired(true),
            column(STAGE).setType(REF).setRefTable(PHASES),
            column(EVENT)));
    schema
        .getTable(PARTICIPANTS)
        .getMetadata()
        .add(column(RECORDS).setType(REFBACK).setRefTable(RECORDS_TABLE).setRefBack(PARTICIPANT));
    schema
        .getTable(INSTRUMENTS)
        .getMetadata()
        .add(
            column("variables")
                .setType(REFBACK)
                .setRefTable(VARIABLES_TABLE)
                .setRefBack(INSTRUMENTS));
    schema
        .getTable(INSTRUMENTS)
        .insert(row(NAME, "a"), row(NAME, "b"), row(NAME, "c"), row(NAME, "d"), row(NAME, "e"));
    schema.getTable(PHASES).insert(row(NAME, "p1"));
    schema.getTable(PHASES).insert(row(NAME, "p2", "parent", "p1"));
    schema.getTable(PHASES).insert(row(NAME, "p3", "parent", "p2"));
    schema
        .getTable(VARIABLES_TABLE)
        .insert(
            row(NAME, "V1", INSTRUMENTS, "a,b"),
            row(NAME, "V2", INSTRUMENTS, "a,b"),
            row(NAME, "V3", INSTRUMENTS, "c"),
            row(NAME, "V4", INSTRUMENTS, "a,a"),
            row(NAME, "V5", INSTRUMENTS, "b"),
            row(NAME, "V6"));
    schema
        .getTable(PARTICIPANTS)
        .insert(
            row(ID, "P1", FEMALE, true, AGE, 10),
            row(ID, "P2", FEMALE, true, AGE, 20),
            row(ID, "P3", FEMALE, false, AGE, 30),
            row(ID, "P4", FEMALE, false, AGE, 40),
            row(ID, "P5", FEMALE, true, AGE, 50),
            row(ID, "P6", FEMALE, false, AGE, 60));
    schema
        .getTable(RECORDS_TABLE)
        .insert(
            row(
                ID,
                "r1",
                PARTICIPANT,
                "P1",
                INSTRUMENT,
                "a",
                EVENT,
                "e1",
                PHASE,
                "p1",
                STAGE,
                "p1"),
            row(ID, "r2", PARTICIPANT, "P1", INSTRUMENT, "d", EVENT, "e2", PHASE, "p2"),
            row(
                ID,
                "r3",
                PARTICIPANT,
                "P2",
                INSTRUMENT,
                "b",
                EVENT,
                "e1",
                PHASE,
                "p1",
                STAGE,
                "p2"),
            row(ID, "r4", PARTICIPANT, "P2", INSTRUMENT, "c", EVENT, "e2", PHASE, "p2"),
            row(ID, "r5", PARTICIPANT, "P3", EVENT, "e1", PHASE, "p1"),
            row(ID, "r6", PARTICIPANT, "P5", INSTRUMENT, "e", EVENT, "e1", PHASE, "p1"),
            row(ID, "r7", PARTICIPANT, "P6", INSTRUMENT, "a", EVENT, "e1", PHASE, "p1"),
            row(ID, "r8", PARTICIPANT, "P6", INSTRUMENT, "a", EVENT, "e2", PHASE, "p2"),
            row(ID, "r9", PARTICIPANT, "P6", INSTRUMENT, "d", EVENT, "e1", PHASE, "p1"),
            row(ID, "r10", PARTICIPANT, "P6", INSTRUMENT, "e", EVENT, "e1", PHASE, "p2"),
            row(ID, "r11", INSTRUMENT, "a", EVENT, "e1", PHASE, "p1"),
            row(ID, "r12", INSTRUMENT, "d", EVENT, "e1", PHASE, "p1"));
  }

  private static void createComposite() {
    database.dropSchemaIfExists(COMPOSITE);
    Schema schema = database.createSchema(COMPOSITE);
    schema.create(table("Resources", column(ID).setPkey()));
    schema.create(
        table(
            INSTRUMENTS,
            column(RESOURCE).setType(REF).setRefTable("Resources").setPkey(),
            column(NAME).setPkey()));
    schema.create(
        table(
            VARIABLES_TABLE,
            column(RESOURCE).setType(REF).setRefTable("Resources").setPkey(),
            column(NAME).setPkey(),
            column(INSTRUMENTS).setType(REF_ARRAY).setRefTable(INSTRUMENTS).setRefLink(RESOURCE)));
    schema.create(
        table(PARTICIPANTS, column(ID).setPkey(), column(FEMALE).setType(BOOL)),
        table(
            RECORDS_TABLE,
            column(ID).setPkey(),
            column(PARTICIPANT).setType(REF).setRefTable(PARTICIPANTS),
            column(INSTRUMENT).setType(REF).setRefTable(INSTRUMENTS)));
    schema
        .getTable(PARTICIPANTS)
        .getMetadata()
        .add(column(RECORDS).setType(REFBACK).setRefTable(RECORDS_TABLE).setRefBack(PARTICIPANT));
    schema
        .getTable(INSTRUMENTS)
        .getMetadata()
        .add(
            column("variables")
                .setType(REFBACK)
                .setRefTable(VARIABLES_TABLE)
                .setRefBack(INSTRUMENTS));
    schema.getTable("Resources").insert(row(ID, "R1"), row(ID, "R2"));
    schema
        .getTable(INSTRUMENTS)
        .insert(
            row(RESOURCE, "R1", NAME, "a"),
            row(RESOURCE, "R1", NAME, "x"),
            row(RESOURCE, "R2", NAME, "a"),
            row(RESOURCE, "R2", NAME, "y"));
    schema
        .getTable(VARIABLES_TABLE)
        .insert(
            row(RESOURCE, "R1", NAME, "V", INSTRUMENTS, "a"),
            row(RESOURCE, "R2", NAME, "W", INSTRUMENTS, "a"));
    schema
        .getTable(PARTICIPANTS)
        .insert(
            row(ID, "P1", FEMALE, true),
            row(ID, "P2", FEMALE, true),
            row(ID, "P3", FEMALE, false),
            row(ID, "P4", FEMALE, false));
    schema
        .getTable(RECORDS_TABLE)
        .insert(
            row(ID, "r1", PARTICIPANT, "P1", INSTRUMENT_RESOURCE, "R1", INSTRUMENT_NAME, "x"),
            row(ID, "r2", PARTICIPANT, "P1", INSTRUMENT_RESOURCE, "R2", INSTRUMENT_NAME, "y"),
            row(ID, "r3", PARTICIPANT, "P2", INSTRUMENT_RESOURCE, "R1", INSTRUMENT_NAME, "a"),
            row(ID, "r4", PARTICIPANT, "P3", INSTRUMENT_RESOURCE, "R2", INSTRUMENT_NAME, "a"),
            row(ID, "r5", PARTICIPANT, "P3", INSTRUMENT_RESOURCE, "R1", INSTRUMENT_NAME, "a"));
  }

  private static void createShared() {
    database.dropSchemaIfExists(SHARED);
    Schema schema = database.createSchema(SHARED);
    schema.create(table("Resources", column(ID).setPkey()));
    schema.create(
        table(
            INSTRUMENTS,
            column(RESOURCE).setType(REF).setRefTable("Resources").setPkey(),
            column(NAME).setPkey()));
    schema.create(
        table(
            VARIABLES_TABLE,
            column(RESOURCE).setType(REF).setRefTable("Resources").setPkey(),
            column(NAME).setPkey(),
            column(INSTRUMENTS).setType(REF_ARRAY).setRefTable(INSTRUMENTS).setRefLink(RESOURCE)));
    schema.create(
        table(
            PARTICIPANTS,
            column(RESOURCE).setType(REF).setRefTable("Resources").setPkey(),
            column(ID).setPkey(),
            column(FEMALE).setType(BOOL)));
    schema.create(
        table(
            RECORDS_TABLE,
            column(RESOURCE).setType(REF).setRefTable("Resources").setPkey(),
            column(ID).setPkey(),
            column(PARTICIPANT).setType(REF).setRefTable(PARTICIPANTS).setRefLink(RESOURCE),
            column(INSTRUMENT).setType(REF).setRefTable(INSTRUMENTS).setRefLink(RESOURCE)));
    schema
        .getTable(PARTICIPANTS)
        .getMetadata()
        .add(column(RECORDS).setType(REFBACK).setRefTable(RECORDS_TABLE).setRefBack(PARTICIPANT));
    schema
        .getTable(INSTRUMENTS)
        .getMetadata()
        .add(
            column("variables")
                .setType(REFBACK)
                .setRefTable(VARIABLES_TABLE)
                .setRefBack(INSTRUMENTS));
    schema.getTable("Resources").insert(row(ID, "R1"), row(ID, "R2"));
    schema
        .getTable(INSTRUMENTS)
        .insert(
            row(RESOURCE, "R1", NAME, "a"),
            row(RESOURCE, "R1", NAME, "x"),
            row(RESOURCE, "R2", NAME, "a"),
            row(RESOURCE, "R2", NAME, "y"));
    schema
        .getTable(VARIABLES_TABLE)
        .insert(
            row(RESOURCE, "R1", NAME, "V", INSTRUMENTS, "a"),
            row(RESOURCE, "R2", NAME, "W", INSTRUMENTS, "a"));
    schema
        .getTable(PARTICIPANTS)
        .insert(
            row(RESOURCE, "R1", ID, "P1", FEMALE, true),
            row(RESOURCE, "R1", ID, "P2", FEMALE, false),
            row(RESOURCE, "R2", ID, "P1", FEMALE, true),
            row(RESOURCE, "R2", ID, "P3", FEMALE, false));
    schema
        .getTable(RECORDS_TABLE)
        .insert(
            row(RESOURCE, "R1", ID, "r1", PARTICIPANT, "P1", INSTRUMENT, "a"),
            row(RESOURCE, "R1", ID, "r2", PARTICIPANT, "P1", INSTRUMENT, "x"),
            row(RESOURCE, "R1", ID, "r3", PARTICIPANT, "P2", INSTRUMENT, "a"),
            row(RESOURCE, "R1", ID, "r4", PARTICIPANT, "P2"),
            row(RESOURCE, "R2", ID, "r5", PARTICIPANT, "P1", INSTRUMENT, "a"),
            row(RESOURCE, "R2", ID, "r6", PARTICIPANT, "P1", INSTRUMENT, "y"),
            row(RESOURCE, "R2", ID, "r7", PARTICIPANT, "P3", INSTRUMENT, "a"));
  }

  private static Map<String, Order> orderBy(Object... pathsAndOrders) {
    Map<String, Order> orderBy = new LinkedHashMap<>();
    for (int i = 0; i < pathsAndOrders.length; i += 2) {
      orderBy.put((String) pathsAndOrders[i], (Order) pathsAndOrders[i + 1]);
    }
    return orderBy;
  }

  private static SelectColumn variablesOf() {
    return s(RECORDS, s(INSTRUMENT, s("variables", s(NAME))));
  }

  private static SelectColumn variablesByStage() {
    return s(RECORDS, s(STAGE, s(NAME)), s(INSTRUMENT, s("variables", s(NAME))));
  }

  private static SelectColumn variablesByPhase() {
    return s(RECORDS, s(PHASE, s(NAME)), s(INSTRUMENT, s("variables", s(NAME))));
  }

  private static Case clinic(String name, UnaryOperator<Query> build) {
    return new Case(name, CLINIC, PATIENTS, build);
  }

  private static Case keys(String name, UnaryOperator<Query> build) {
    return new Case(name, KEYS, PATIENTS, build);
  }

  private static Case variables(String name, UnaryOperator<Query> build) {
    return new Case(name, VARIABLES, PARTICIPANTS, build);
  }

  private static Case composite(String name, UnaryOperator<Query> build) {
    return new Case(name, COMPOSITE, PARTICIPANTS, build);
  }

  private static Case instruments(String name, UnaryOperator<Query> build) {
    return new Case(name, VARIABLES, INSTRUMENTS, build);
  }

  private static Case compositeInstruments(String name, UnaryOperator<Query> build) {
    return new Case(name, COMPOSITE, INSTRUMENTS, build);
  }

  private static Case childless(String name, UnaryOperator<Query> build) {
    return new Case(name, CHILDLESS, PATIENTS, build);
  }

  private static Case shared(String name, UnaryOperator<Query> build) {
    return new Case(name, SHARED, PARTICIPANTS, build);
  }

  static Stream<Case> groupedCounts() {
    return Stream.of(
            listGroupedCounts(),
            baseTableGroupedCounts(),
            baseTableDimensionGroupedCounts(),
            keyGroupedCounts(),
            variableGroupedCounts(),
            refbackArrayGroupedCounts(),
            arrayDimensionGroupedCounts(),
            equalFilterGroupedCounts(),
            binGroupedCounts(),
            levelGroupedCounts(),
            repeatedListRowGroupedCounts(),
            termAndKeyFilterGroupedCounts(),
            aggregatedListGroupedCounts(),
            enumGroupedCounts(),
            aggregatesOnTwoTablesGroupedCounts())
        .flatMap(Arrays::stream);
  }

  private static Case[] listGroupedCounts() {
    return new Case[] {
      clinic(
          "base rows per type, with a null type, orphans and an ancestor-only list row",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "type with a value of its own",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(MALIGNANT))))),
      clinic(
          "sums and averages on the list, each value once",
          q ->
              q.select(
                  s(COUNT),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(AVG, s("score")), s(TYPE, s(NAME))))),
      clinic(
          "linked table filter on a ref of the list",
          q ->
              q.select(
                  s(COUNT),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME))).where(f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "filter on a column of the base table",
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(ALIVE, EQUALS, true))),
      clinic(
          "base table filter through the list keeps every list row",
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, NORMAL))))),
      clinic(
          "base table filter and linked table filter together",
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, NORMAL))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "base rows without a list row through is_null on the list",
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(SAMPLES, IS_NULL, true))),
      clinic(
          "search", q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))).search("P1")),
      clinic(
          "order by count, limit and offset",
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(2)
                  .offset(1)),
      clinic(
          "order by a dimension of the list, descending",
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .orderBy(orderBy("samples.type.name", Order.DESC))),
      clinic(
          "year and array dimensions of the list, with duplicate elements",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(COLLECTED), s(MARKS)))),
      clinic(
          "nested list below the list",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      new Case(
          "base table is the ancestor table",
          CLINIC,
          PERSONS,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
    };
  }

  private static Case[] baseTableGroupedCounts() {
    return new Case[] {
      clinic("the total only", q -> q.select(s(COUNT))),
      clinic(
          "base table dimensions through a bool and a ref",
          q -> q.select(s(COUNT), s(ALIVE), s(WARD, s(NAME)))),
      clinic(
          "sums and averages on the base table",
          q -> q.select(s(COUNT), s(ALIVE), s(SUM, s(AGE)), s(AVG, s(AGE)))),
      clinic(
          "a ref_array with duplicate elements as a dimension",
          q -> q.select(s(COUNT), s(TAGS, s(COUNT), s(NAME)))),
      clinic(
          "a bool_array with duplicate elements on the base table",
          q -> q.select(s(COUNT), s("flags"))),
      clinic(
          "ref_array and a list together",
          q -> q.select(s(COUNT), s(TAGS, s(NAME)), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
    };
  }

  private static Case[] baseTableDimensionGroupedCounts() {
    return new Case[] {
      clinic(
          "base table dimension next to a list",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "nested lists with a base table dimension",
          q ->
              q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      clinic(
          "a ref below the list",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(MALIGNANT))))),
      clinic(
          "aggregates on the list with a base table dimension",
          q ->
              q.select(
                  s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))),
      clinic(
          "linked table filter on the list with a base table dimension",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME))).where(f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "base table filter, order and limit with a base table dimension",
          q ->
              q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(ALIVE, EQUALS, true))
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(3)),
      clinic(
          "one list selected twice under aliases with two filters",
          q ->
              q.select(
                  s(COUNT),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                      .as("first")
                      .where(f(TYPE, f(NAME, EQUALS, TUMOUR))),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                      .as("second")
                      .where(f(TYPE, f(NAME, EQUALS, NORMAL))))),
      clinic("list without dimensions", q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT)))),
      clinic(
          "list that only holds aggregates",
          q -> q.select(s(COUNT), s(SAMPLES, s(SUM, s(WEIGHT))))),
      clinic(
          "order by the count of a linked table, limit and offset",
          q ->
              q.select(
                      s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))
                  .orderBy(orderBy("samples._count", Order.DESC))
                  .limit(3)
                  .offset(1)),
      clinic(
          "order by a base table count, then a linked table count, then a dimension",
          q ->
              q.select(
                      s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))
                  .orderBy(
                      orderBy(COUNT, Order.DESC, "samples._count", Order.ASC, ALIVE, Order.DESC))
                  .limit(4)
                  .offset(1)),
      clinic(
          "nested list below a list that holds no dimension of its own",
          q -> q.select(s(COUNT), s(SAMPLES, s(ALIQUOTS, s(COUNT), s(FROZEN))))),
    };
  }

  private static Case[] keyGroupedCounts() {
    return new Case[] {
      keys(
          "composite key: base rows per type",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      keys(
          "composite key: order by count, limit and offset",
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(1)
                  .offset(2)),
      keys(
          "composite key: base table filter and linked table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, NORMAL))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      keys(
          "composite key: search",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))).search("P1")),
      keys(
          "composite key: sums",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))),
      keys(
          "a linked table that only holds aggregates, next to a base table dimension",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(SUM, s(WEIGHT)), s(AVG, s(WEIGHT))))),
      keys(
          "self reference: children of a patient",
          q -> q.select(s(COUNT), s(CHILDREN, s(COUNT), s(ALIVE)))),
      keys(
          "composite key list next to a base table dimension",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
    };
  }

  private static Case[] variableGroupedCounts() {
    return new Case[] {
      variables("variable sets: plain", q -> q.select(s(COUNT), variablesOf())),
      variables(
          "level 2 on a dimension of the list, next to the variables",
          q ->
              q.select(
                  s(COUNT),
                  s(
                      RECORDS,
                      s(PHASE, s(NAME)).level(2),
                      s(INSTRUMENT, s(VARIABLES_LIST, s(NAME)))))),
      variables(
          "variable sets: base table dimension", q -> q.select(s(COUNT), s(FEMALE), variablesOf())),
      variables(
          "variable sets: base table filter",
          q -> q.select(s(COUNT), variablesOf()).where(f(FEMALE, EQUALS, true))),
      variables(
          "variable sets: linked table filter on the records",
          q -> q.select(s(COUNT), variablesOf().where(f(EVENT, EQUALS, "e1")))),
      variables(
          "variable sets: linked table filter, base table filter and base table dimension",
          q ->
              q.select(s(COUNT), s(FEMALE), variablesOf().where(f(EVENT, EQUALS, "e1")))
                  .where(f(ID, EQUALS, "P1", "P2", "P6"))),
      variables(
          "variable sets: order by count, limit and offset",
          q ->
              q.select(s(COUNT), variablesOf())
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(3)
                  .offset(1)),
      variables("variable sets: search", q -> q.select(s(COUNT), variablesOf()).search("P6")),
      variables(
          "variable sets: order by the variable, descending",
          q ->
              q.select(s(COUNT), variablesOf())
                  .orderBy(orderBy("records.instrument.variables.name", Order.DESC))),
      variables(
          "variable sets: no total on the base table", q -> q.select(s(FEMALE), variablesOf())),
      variables(
          "sum on the base table with the variables",
          q -> q.select(s(COUNT), s(SUM, s(AGE)), variablesOf())),
      variables(
          "records with the instrument as dimension",
          q -> q.select(s(COUNT), s(RECORDS, s(COUNT), s(INSTRUMENT, s(NAME))))),
      variables(
          "records with the instrument next to a base table dimension",
          q -> q.select(s(COUNT), s(FEMALE), s(RECORDS, s(COUNT), s(INSTRUMENT, s(NAME))))),
      variables("variable sets, ref dimension: plain", q -> q.select(s(COUNT), variablesByPhase())),
      variables(
          "variable sets, ref dimension: linked table filter pins one value",
          q -> q.select(s(COUNT), variablesByPhase().where(f(PHASE, f(NAME, EQUALS, "p1"))))),
      variables(
          "variable sets, ref dimension: base table filter and base table dimension",
          q -> q.select(s(COUNT), s(FEMALE), variablesByPhase()).where(f(FEMALE, EQUALS, true))),
      variables(
          "variable sets, ref dimension: base table filter only",
          q -> q.select(s(COUNT), variablesByPhase()).where(f(ID, EQUALS, "P1", "P3", "P5", "P6"))),
      variables(
          "variable sets, ref dimension: base table filter leaves out the base rows with a list row without ref",
          q -> q.select(s(COUNT), variablesByPhase()).where(f(ID, EQUALS, "P1", "P2", "P6"))),
      variables(
          "variable sets, ref dimension: base table filter and linked table filter",
          q ->
              q.select(s(COUNT), variablesByPhase().where(f(PHASE, f(NAME, EQUALS, "p2"))))
                  .where(f(ID, EQUALS, "P1", "P2", "P3", "P6"))),
      variables(
          "variable sets, an optional ref dimension", q -> q.select(s(COUNT), variablesByStage())),
      shared(
          "variable sets, a resource column shared by the keys: plain",
          q -> q.select(s(COUNT), variablesOf())),
      shared(
          "variable sets, a resource column shared by the keys: base table filter",
          q -> q.select(s(COUNT), variablesOf()).where(f(FEMALE, EQUALS, true))),
      shared(
          "variable sets, a resource column shared by the keys: base table dimension",
          q -> q.select(s(COUNT), s(FEMALE), variablesOf())),
      new Case(
          "a base table filter through a ref and a list",
          VARIABLES,
          RECORDS_TABLE,
          q ->
              q.select(s(COUNT), s(PHASE, s(NAME)))
                  .where(
                      f(EVENT, EQUALS, "e1", "e2"),
                      f(INSTRUMENT, f(VARIABLES_LIST, f(NAME, EQUALS, "V1", "V3"))))),
      variables(
          "a base table filter, and a list filter through a ref and a list",
          q ->
              q.select(
                      s(COUNT),
                      s(RECORDS, s(COUNT), s(PHASE, s(NAME)))
                          .where(f(INSTRUMENT, f(VARIABLES_LIST, f(NAME, EQUALS, "V1", "V3")))))
                  .where(f(FEMALE, EQUALS, true))),
      composite("variable sets, composite keys: plain", q -> q.select(s(COUNT), variablesOf())),
      composite(
          "variable sets, composite keys: base table dimension",
          q -> q.select(s(COUNT), s(FEMALE), variablesOf())),
      composite(
          "variable sets, composite keys: base table filter",
          q -> q.select(s(COUNT), variablesOf()).where(f(FEMALE, EQUALS, true))),
    };
  }

  private static Case[] refbackArrayGroupedCounts() {
    return new Case[] {
      instruments(
          "refback over a ref_array: list rows per base row, a repeated element and base rows without list rows",
          q -> q.select(s(COUNT), s(VARIABLES_LIST, s(COUNT), s(NAME)))),
      instruments(
          "refback over a ref_array: base table filter and linked table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(VARIABLES_LIST, s(COUNT), s(NAME)).where(f(NAME, EQUALS, "V1", "V4")))
                  .where(f(NAME, EQUALS, "a", "b", "c"))),
      compositeInstruments(
          "refback over a ref_array: a key column shared with the base table key",
          q -> q.select(s(COUNT), s(VARIABLES_LIST, s(COUNT), s(NAME)))),
    };
  }

  private static Case[] arrayDimensionGroupedCounts() {
    return new Case[] {
      clinic(
          "a ref_array dimension of the list, with repeated elements and empty arrays",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(LABELS, s(NAME))))),
      clinic(
          "a ref_array dimension of the list, counted on its own",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(LABELS, s(COUNT), s(NAME))))),
      clinic(
          "a ref_array dimension of the list, grouped by a value of its table",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(LABELS, s(MALIGNANT))))),
      clinic(
          "a ref_array with a linked table filter",
          q -> q.select(s(COUNT), s(TAGS, s(COUNT), s(NAME)).where(f(NAME, EQUALS, TUMOUR)))),
    };
  }

  private static Case[] binGroupedCounts() {
    return new Case[] {
      clinic("a number bin on the base table", q -> q.select(s(COUNT), s(AGE), s(ALIVE))),
      clinic(
          "a number bin on the base table next to a list",
          q -> q.select(s(COUNT), s(AGE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "a date break bin and a date period bin on the list",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(SEEN), s(RECEIVED)))),
      clinic(
          "a date break bin on the list next to a base table bin",
          q -> q.select(s(COUNT), s(AGE), s(SAMPLES, s(COUNT), s(SEEN)))),
      clinic(
          "bins ordered descending with a limit",
          q ->
              q.select(s(COUNT), s(AGE), s(SAMPLES, s(COUNT), s(RECEIVED)))
                  .orderBy(orderBy(AGE, Order.DESC, "samples.received", Order.DESC))
                  .limit(4)),
    };
  }

  private static Case[] termAndKeyFilterGroupedCounts() {
    return new Case[] {
      clinic(
          "a term with its children: base table filter on an ontology_array",
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(f(DISEASES, MATCH_ANY_INCLUDING_CHILDREN, "heart", "diabetes"))),
      clinic(
          "a term with its children: base table filter on an ontology, a term without children",
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(f(DISEASE, MATCH_ANY_INCLUDING_CHILDREN, "cardio", "hypertension"))),
      clinic(
          "a term with its children: a term the ontology does not hold matches nothing",
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(f(DISEASES, MATCH_ANY_INCLUDING_CHILDREN, "unknown"))),
      clinic(
          "a term with its children: nested filter below a list, and its linked table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(DXS, MATCH_ANY_INCLUDING_CHILDREN, "cardio")))
                  .where(f(SAMPLES, f(DXS, MATCH_ANY_INCLUDING_CHILDREN, "cardio")))),
      clinic(
          "a term with its children: nested filter on an ontology below a list, only as a base table filter",
          q ->
              q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(SAMPLES, f(DX, MATCH_ANY_INCLUDING_CHILDREN, "cardio")))),
      clinic(
          "a term with its children: an ontology of the list in a linked table filter and in the base table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(DX, MATCH_ANY_INCLUDING_CHILDREN, "heart")))
                  .where(f(SAMPLES, f(DX, MATCH_ANY_INCLUDING_CHILDREN, "heart")))),
      clinic(
          "a term with its children: an ontology of the list in a linked table filter only",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME)))
                      .where(f(DX, MATCH_ANY_INCLUDING_CHILDREN, "cardio")))),
      clinic(
          "a term with its children: an ontology of the base table in the base table filter and a list ontology_array in a linked table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(DXS, MATCH_ANY_INCLUDING_CHILDREN, "heart", "diabetes")))
                  .where(f(DISEASE, MATCH_ANY_INCLUDING_CHILDREN, "cardio"))),
      clinic(
          "key filter: the key of an ontology, and of a ref",
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(
                      f(DISEASE, f(NAME, EQUALS, "cardio", "hypertension")),
                      f(WARD, f(NAME, EQUALS, "w1", "w2")))),
      clinic(
          "key filter: not_equals on the key of a ref",
          q -> q.select(s(COUNT), s(ALIVE)).where(f(WARD, f(NAME, NOT_EQUALS, "w1")))),
      clinic(
          "key filter: like on the key of an ontology",
          q -> q.select(s(COUNT), s(ALIVE)).where(f(DISEASE, f(NAME, LIKE, "%hyp%")))),
      clinic(
          "key filter: below a list, equal to the base table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR, "orphanOnly"))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR, "orphanOnly"))))),
      clinic(
          "key filter: another column of the referenced row",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(MALIGNANT, EQUALS, true))))
                  .where(f(SAMPLES, f(TYPE, f(MALIGNANT, EQUALS, true))))),
    };
  }

  private static Case[] aggregatedListGroupedCounts() {
    return new Case[] {
      keys(
          "a list with a composite key and aggregates",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(AVG, s(WEIGHT)), s(TYPE, s(NAME))))),
      childless(
          "a list that is not counted, with a counted list below it that some list rows lack",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      clinic(
          "a list with an aggregate and a ref below it",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(MALIGNANT))))),
      clinic(
          "a list with an aggregate and a list below it",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(ALIQUOTS, s(FROZEN))))),
      clinic(
          "a list that is not counted",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(TYPE, s(NAME))))),
      clinic(
          "a list with an aggregate and an array value",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(MARKS)))),
    };
  }

  private static Case[] repeatedListRowGroupedCounts() {
    return new Case[] {
      clinic(
          "a counted list next to a ref_array of the base table that repeats a value",
          q -> q.select(s(COUNT), s(TAGS, s(MALIGNANT)), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT))))),
      clinic(
          "a counted list next to a level that merges two terms",
          q ->
              q.select(
                  s(COUNT),
                  s(DISEASES, s(NAME)).level(1),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT))))),
      clinic(
          "a counted list next to the same list read under an alias with a level",
          q ->
              q.select(
                  s(COUNT),
                  s(SAMPLES, s(COUNT)).as("first"),
                  s(SAMPLES, s(DX, s(NAME)).level(1)).as("second"))),
      new Case(
          "two optional lists with boolean keys",
          CLINIC,
          SAMPLES_TABLE,
          q -> q.select(s(COUNT), s(TYPE, s(MALIGNANT)), s(ALIQUOTS, s(FROZEN)))),
      new Case(
          "two optional lists with boolean keys and a count",
          CLINIC,
          SAMPLES_TABLE,
          q -> q.select(s(COUNT), s(TYPE, s(MALIGNANT)), s(ALIQUOTS, s(COUNT), s(FROZEN)))),
      new Case(
          "a column of a subclass read through a ref to the base table",
          CLINIC,
          SAMPLES_TABLE,
          q -> q.select(s(COUNT), s(PERSON, s(ALIVE)))),
      new Case(
          "a column of a subclass read on the base table",
          CLINIC,
          PERSONS,
          q -> q.select(s(COUNT), s(ALIVE))),
      new Case(
          "a column of a subclass read on the base table next to a list",
          CLINIC,
          PERSONS,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT)))),
    };
  }

  private static Case[] levelGroupedCounts() {
    return new Case[] {
      clinic(
          "level 2 on a ref of the base table, with terms above and below it",
          q -> q.select(s(COUNT), s(DISEASE, s(NAME)).level(2))),
      clinic(
          "level 1 on a ref of the base table next to another ref",
          q -> q.select(s(COUNT), s(DISEASE, s(NAME)).level(1), s(WARD, s(NAME)))),
      clinic(
          "level 2 on an ontology_array of the base table, two terms under one ancestor",
          q -> q.select(s(COUNT), s(DISEASES, s(NAME)).level(2))),
      clinic(
          "level 2 on a filtered ontology_array counts a base row once",
          q ->
              q.select(
                  s(COUNT),
                  s(DISEASES, s(COUNT), s(NAME))
                      .level(2)
                      .where(f(NAME, EQUALS, "arrhythmia", "hypertension")))),
      clinic(
          "level 2 on the base table next to a list",
          q ->
              q.select(
                  s(COUNT), s(DISEASE, s(NAME)).level(2), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "level 2 on a ref of the list",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(DX, s(NAME)).level(2)))),
      clinic(
          "level 2 on an ontology_array of the list, read for its label only",
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(DXS, s(COUNT), s(NAME)).level(2)))),
      clinic(
          "level 2 on an ontology_array of the list with a base table dimension",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(DXS, s(NAME)).level(2)))),
    };
  }

  private static Case[] equalFilterGroupedCounts() {
    return new Case[] {
      clinic(
          "linked table filter equal to the base table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "linked table filter equal to the base table filter, and a second base table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(ID, EQUALS, "P1", "P3"), f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "linked table filter equal to the base table filter, with a base table dimension",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "linked table filter equal to the base table filter, with a base table dimension, and a second base table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(ID, EQUALS, "P1", "P3"), f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "linked table filter narrower than the base table filter keeps the base rows without a match",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, NORMAL))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR, NORMAL))))),
      clinic(
          "one list under two aliases, only the first equal to the base table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .as("first")
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .as("second")
                          .where(f(TYPE, f(NAME, EQUALS, NORMAL))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      keys(
          "composite key list, linked table filter equal to the base table filter",
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      variables(
          "variable sets: linked table filter equal to the base table filter",
          q ->
              q.select(s(COUNT), variablesOf().where(f(EVENT, EQUALS, "e1")))
                  .where(f(RECORDS, f(EVENT, EQUALS, "e1")))),
    };
  }

  private static Case[] enumGroupedCounts() {
    return new Case[] {
      clinic(
          "an enum on the base table next to a list",
          q -> q.select(s(COUNT), s(GRADE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "an enum on the list, with a null value and a base table dimension",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(GRADE)))),
      clinic(
          "an enum_array with duplicate elements on the base table",
          q -> q.select(s(COUNT), s(GRADES))),
      clinic(
          "an enum_array with duplicate elements on the list",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(GRADES)))),
      clinic(
          "an enum and an enum_array of the base table next to an enum of a summed list",
          q ->
              q.select(
                  s(COUNT),
                  s(GRADE),
                  s(GRADES),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(GRADE)))),
    };
  }

  private static Case[] aggregatesOnTwoTablesGroupedCounts() {
    return new Case[] {
      clinic(
          "base table and list counted, the list summed, next to a base table dimension",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(AVG, s("score")), s(TYPE, s(NAME))))),
      clinic(
          "base table and list counted, the list summed, beside a level on the base table",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(DISEASES, s(NAME)).level(1),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))),
      clinic(
          "base table and list counted, the list summed, beside a value of a ref_array on the base table",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(TAGS, s(MALIGNANT)),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))),
      clinic(
          "base table and list counted, the list summed, beside a binned array on the base table",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(VISITS),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))),
      clinic(
          "base table and list counted, the list beside a binned array holding two dates of one year",
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TAKENS)))),
      clinic(
          "base table, list and list below it counted and summed, next to a base table dimension",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(
                      SAMPLES,
                      s(COUNT),
                      s(SUM, s(WEIGHT)),
                      s(TYPE, s(NAME)),
                      s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      clinic(
          "base table and a list below a list counted, the list above it only summed, no base table dimension",
          q ->
              q.select(
                  s(COUNT),
                  s(
                      SAMPLES,
                      s(SUM, s(WEIGHT)),
                      s(TYPE, s(NAME)),
                      s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      clinic(
          "a counted and summed list with a value of a ref_array below it, next to a base table dimension",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(LABELS, s(MALIGNANT))))),
      clinic(
          "a counted list beside a list without dimensions that is counted and summed",
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))).as("typed"),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT))).as("plain"))),
    };
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("groupedCounts")
  void groupedCountGivesTheStoredGroups(Case groupBy) {
    Schema schema = database.getSchema(groupBy.schema());
    String json = groupBy.build().apply(schema.groupBy(groupBy.baseTable())).retrieveJSON();
    assertEquals(stored(groupBy.name()), json);
  }

  private static final String ABSENT = BASE + "_absent";
  private static final String TEAM = "TeamA";
  private static final Username TEAM_MEMBER = new Username(BASE + "_teamMember");
  private static final String VARIANT = "variant";
  private static final String VARIANTS = "Variants";

  private static Schema createAbsentRefs() {
    database.becomeAdmin();
    database.dropSchemaIfExists(ABSENT);
    Schema schema = database.createSchema(ABSENT);
    schema.create(
        table(
            "Genes",
            column("symbol").setPkey(),
            column("panel").setType(ENUM).setAllowedValues("a", "b")),
        table(VARIANTS, column(ID).setPkey(), column("gene").setType(REF).setRefTable("Genes")),
        table("Samples", column(ID).setPkey()),
        table(
            "Calls",
            column(ID).setPkey(),
            column("sample").setType(REF).setRefTable("Samples"),
            column(VARIANT).setType(REF).setRefTable(VARIANTS).setRequired(true)));
    schema
        .getTable("Samples")
        .getMetadata()
        .add(column("calls").setType(REFBACK).setRefTable("Calls").setRefBack("sample"));
    schema.createRole(TEAM);
    schema.createRole("Other");
    for (String table : new String[] {"Genes", "Samples", "Calls"}) {
      schema.grant(TEAM, new TablePermission(table).select(true));
    }
    schema.grant(TEAM, new TablePermission(VARIANTS).select(true).rowLevel(true));
    schema
        .getTable("Genes")
        .insert(row("symbol", "g1", "panel", "a"), row("symbol", "g2", "panel", "b"));
    schema
        .getTable(VARIANTS)
        .insert(
            new Row()
                .setString(ID, "v1")
                .setString("gene", "g1")
                .set(Constants.MG_ROLES, new String[] {TEAM}),
            new Row()
                .setString(ID, "v2")
                .setString("gene", "g2")
                .set(Constants.MG_ROLES, new String[] {"Other"}),
            new Row().setString(ID, "v3").set(Constants.MG_ROLES, new String[] {TEAM}));
    schema.getTable("Samples").insert(row(ID, "s1"), row(ID, "s2"));
    schema
        .getTable("Calls")
        .insert(
            row(ID, "c1", "sample", "s1", VARIANT, "v1"),
            row(ID, "c2", "sample", "s1", VARIANT, "v2"),
            row(ID, "c3", "sample", "s2", VARIANT, "v3"));
    return schema;
  }

  @Test
  void aRequiredRefThatFailsTheFilterOnItsTable_countsAsAbsent() {
    Schema schema = createAbsentRefs();
    SelectColumn calls =
        s("calls", s(COUNT), s(VARIANT, s("gene", s("panel"))).where(f(ID, EQUALS, "v1")));
    String json = schema.groupBy("Samples").select(s(COUNT), calls).retrieveJSON();
    assertEquals(stored("aRequiredRefThatFailsTheFilterOnItsTable"), json);
  }

  @Test
  void aGroupedCountInATransaction_countsTheRowsThatItAdded() {
    createAbsentRefs();
    database.tx(
        db -> {
          Schema inTransaction = db.getSchema(ABSENT);
          inTransaction.getTable("Samples").insert(row(ID, "s3"));
          String json = inTransaction.groupBy("Samples").select(s(COUNT)).retrieveJSON();
          assertEquals("{\"Samples_groupBy\":[{\"_count\":3}]}", json);
        });
  }

  @Test
  void aRecordThatRequiresAHiddenRow_countsAsNoRecord() {
    Schema schema = createAbsentRefs();
    Username user = new Username("sqlgroupbyanswers_teama");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    schema.addMember(user, TEAM);
    SelectColumn calls = s("calls", s(COUNT), s(VARIANT, s("gene", s("panel"))));
    try {
      database.setActiveUser(user);
      Schema asUser = database.getSchema(ABSENT);
      String json = asUser.groupBy("Samples").select(s(COUNT), calls).retrieveJSON();
      assertEquals(stored("aRecordThatRequiresAHiddenRow"), json);
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void aBaseTableWithRowLevelRights_countsOnlyTheRowsThatTheUserMaySee() {
    Schema schema = createAbsentRefs();
    Username user = new Username("sqlgroupbyanswers_teama");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    schema.addMember(user, TEAM);
    assertEquals(
        "{\"Variants_groupBy\":[{\"_count\":3}]}",
        schema.groupBy(VARIANTS).select(s(COUNT)).retrieveJSON());
    try {
      database.setActiveUser(user);
      Schema asUser = database.getSchema(ABSENT);
      assertEquals(
          "{\"Variants_groupBy\":[{\"_count\":2}]}",
          asUser.groupBy(VARIANTS).select(s(COUNT)).retrieveJSON());
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void aBaseRowThatRequiresAHiddenRow_countsInTheNullGroup() {
    Schema schema = createAbsentRefs();
    Username user = new Username("sqlgroupbyanswers_teama");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    schema.addMember(user, TEAM);
    SelectColumn variant = s(VARIANT, s(ID));
    try {
      database.setActiveUser(user);
      Schema asUser = database.getSchema(ABSENT);
      String json = asUser.groupBy("Calls").select(s(COUNT), variant).retrieveJSON();
      assertEquals(stored("aBaseRowThatRequiresAHiddenRow"), json);
      assertEquals(
          "{\"Calls_groupBy\":[{\"_count\":1,\"variant\":{\"id\":\"v1\"}},"
              + "{\"_count\":1,\"variant\":{\"id\":\"v3\"}},"
              + "{\"_count\":1,\"variant\":null}]}",
          json);
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void aFilterOnARequiredRef_bringsARecordThatRequiresAHiddenRowBackInTheNullGroup() {
    Schema schema = createAbsentRefs();
    addTeamMember(schema);
    SelectColumn calls =
        s("calls", s(COUNT), s(VARIANT, s("gene", s("panel"))).where(f(ID, EQUALS, "v1")));
    try {
      database.setActiveUser(TEAM_MEMBER);
      Schema asUser = database.getSchema(ABSENT);
      String json = asUser.groupBy("Samples").select(s(COUNT), calls).retrieveJSON();
      assertEquals(
          "{\"Samples_groupBy\":["
              + "{\"_count\":1,\"calls\":{\"_count\":1,\"variant\":{\"gene\":{\"panel\":\"a\"}}}},"
              + "{\"_count\":2,\"calls\":{\"_count\":2,\"variant\":null}}]}",
          json);
    } finally {
      database.becomeAdmin();
    }
  }

  @Test
  void aRowBehindARefOfTheBaseTableThatRequiresAHiddenRow_countsAsNoRow() {
    String schemaName = BASE + "_hiddenGene";
    database.becomeAdmin();
    database.dropSchemaIfExists(schemaName);
    Schema schema = database.createSchema(schemaName);
    schema.create(
        table("Genes", column("symbol").setPkey()),
        table(
            VARIANTS,
            column(ID).setPkey(),
            column("gene").setType(REF).setRefTable("Genes").setRequired(true)),
        table(
            "Calls",
            column(ID).setPkey(),
            column(VARIANT).setType(REF).setRefTable(VARIANTS).setRequired(true)));
    schema.createRole(TEAM);
    schema.createRole("Other");
    schema.grant(TEAM, new TablePermission(VARIANTS).select(true));
    schema.grant(TEAM, new TablePermission("Calls").select(true));
    schema.grant(TEAM, new TablePermission("Genes").select(true).rowLevel(true));
    schema
        .getTable("Genes")
        .insert(
            new Row().setString("symbol", "g1").set(Constants.MG_ROLES, new String[] {TEAM}),
            new Row().setString("symbol", "g2").set(Constants.MG_ROLES, new String[] {"Other"}));
    schema.getTable(VARIANTS).insert(row(ID, "v1", "gene", "g1"), row(ID, "v2", "gene", "g2"));
    schema.getTable("Calls").insert(row(ID, "c1", VARIANT, "v1"), row(ID, "c2", VARIANT, "v2"));
    addTeamMember(schema);
    try {
      database.setActiveUser(TEAM_MEMBER);
      String json =
          database
              .getSchema(schemaName)
              .groupBy("Calls")
              .select(s(COUNT), s(VARIANT, s("gene", s("symbol"))))
              .retrieveJSON();
      assertEquals(
          "{\"Calls_groupBy\":[{\"_count\":1,\"variant\":{\"gene\":{\"symbol\":\"g1\"}}},"
              + "{\"_count\":1,\"variant\":null}]}",
          json);
    } finally {
      database.becomeAdmin();
    }
  }

  private static void addTeamMember(Schema schema) {
    if (!database.hasUser(TEAM_MEMBER)) {
      database.addUser(TEAM_MEMBER);
    }
    schema.addMember(TEAM_MEMBER, TEAM);
  }

  @Test
  void atCount_aSearchAndALabelAreRefused() {
    Schema schema = createAbsentRefs();
    Username user = new Username("sqlgroupbyanswers_levels");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    schema.addMember(user, "Count");
    String expected = schema.groupBy("Samples").select(s(COUNT)).retrieveJSON();
    try {
      database.setActiveUser(user);
      Schema asCount = database.getSchema(ABSENT);
      assertEquals(expected, asCount.groupBy("Samples").select(s(COUNT)).retrieveJSON());
      assertThrows(
          MolgenisException.class,
          () -> asCount.groupBy("Samples").select(s(COUNT)).search("s1").retrieveJSON());
      assertThrows(
          MolgenisException.class,
          () -> asCount.groupBy("Samples").select(s("calls", s(ID))).retrieveJSON());
    } finally {
      database.becomeAdmin();
    }
  }

  private static final String HIDDEN_INSTRUMENTS = BASE + "_hiddenInstruments";

  private static Schema createHiddenInstruments() {
    database.becomeAdmin();
    database.dropSchemaIfExists(HIDDEN_INSTRUMENTS);
    Schema schema = database.createSchema(HIDDEN_INSTRUMENTS);
    schema.create(
        table(INSTRUMENTS, column(NAME).setPkey()),
        table(
            "Variables",
            column(NAME).setPkey(),
            column("instruments").setType(REF_ARRAY).setRefTable(INSTRUMENTS)),
        table("Participants", column(ID).setPkey()),
        table(
            "Records",
            column(ID).setPkey(),
            column("participant").setType(REF).setRefTable("Participants"),
            column("instrument").setType(REF).setRefTable(INSTRUMENTS)));
    schema
        .getTable("Participants")
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable("Records").setRefBack("participant"));
    schema
        .getTable(INSTRUMENTS)
        .getMetadata()
        .add(
            column("variables")
                .setType(REFBACK)
                .setRefTable("Variables")
                .setRefBack("instruments"));
    schema.createRole(TEAM);
    schema.createRole("Other");
    for (String table : new String[] {"Variables", "Participants", "Records"}) {
      schema.grant(TEAM, new TablePermission(table).select(true));
    }
    schema.grant(TEAM, new TablePermission(INSTRUMENTS).select(true).rowLevel(true));
    schema
        .getTable(INSTRUMENTS)
        .insert(
            new Row().setString(NAME, "a").set(Constants.MG_ROLES, new String[] {TEAM}),
            new Row().setString(NAME, "b").set(Constants.MG_ROLES, new String[] {"Other"}),
            new Row().setString(NAME, "c").set(Constants.MG_ROLES, new String[] {TEAM}));
    schema
        .getTable("Variables")
        .insert(
            row(NAME, "V1", "instruments", "a"),
            row(NAME, "V2", "instruments", "b"),
            row(NAME, "V3", "instruments", "a,b"));
    schema.getTable("Participants").insert(row(ID, "P1"), row(ID, "P2"), row(ID, "P3"));
    schema
        .getTable("Records")
        .insert(
            row(ID, "r1", "participant", "P1", "instrument", "a"),
            row(ID, "r2", "participant", "P2", "instrument", "b"),
            row(ID, "r3", "participant", "P3", "instrument", "c"));
    return schema;
  }

  @Test
  void variablesOfAHiddenInstrument_doNotCount() {
    Schema schema = createHiddenInstruments();
    Username user = new Username("sqlgroupbyanswers_teamb");
    if (!database.hasUser(user)) {
      database.addUser(user);
    }
    schema.addMember(user, TEAM);
    SelectColumn records = s("records", s("instrument", s("variables", s(NAME))));
    try {
      database.setActiveUser(user);
      Schema asUser = database.getSchema(HIDDEN_INSTRUMENTS);
      String json = asUser.groupBy("Participants").select(s(COUNT), records).retrieveJSON();
      assertEquals(stored("variablesOfAHiddenInstrument"), json);
    } finally {
      database.becomeAdmin();
    }
  }

  private static final String WIDE = BASE + "_wide";

  private static Schema createWide() {
    database.becomeAdmin();
    database.dropSchemaIfExists(WIDE);
    Schema schema = database.createSchema(WIDE);
    schema.create(table("Targets", column(ID).setPkey(), column("flag").setType(BOOL)));
    schema.create(
        table(
            "Roots",
            column(ID).setPkey(),
            column("r0").setType(REF).setRefTable("Targets"),
            column("r1").setType(REF).setRefTable("Targets")));
    schema.getTable("Targets").insert(row(ID, "t1", "flag", true), row(ID, "t2", "flag", false));
    schema.getTable("Roots").insert(row(ID, "a", "r0", "t1"), row(ID, "b"));
    return schema;
  }

  @Test
  void twoOptionalRefsReadForABoolean_giveAGroupPerCombination() {
    Schema schema = createWide();
    String json =
        schema
            .groupBy("Roots")
            .select(s(COUNT), s("r0", s("flag")), s("r1", s("flag")))
            .retrieveJSON();
    assertEquals(stored("twoOptionalRefsReadForABoolean"), json);
  }

  private static final String SUBCLASS_REQUIRED = BASE + "_subclassRequired";
  private static final String SUBCLASS_RECORDS = BASE + "_subclassRecords";

  private static Schema createSubclassRequired() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SUBCLASS_REQUIRED);
    Schema schema = database.createSchema(SUBCLASS_REQUIRED);
    schema.create(table("Wards", column(NAME).setPkey(), column("open").setType(BOOL)));
    schema.create(table(PERSONS, column(ID).setPkey(), column("old").setType(BOOL)));
    schema.create(
        table("Patients", column("ward").setType(REF).setRefTable("Wards").setRequired(true))
            .setInheritName(PERSONS));
    schema.create(
        table("Samples", column(ID).setPkey(), column("person").setType(REF).setRefTable(PERSONS)));
    schema
        .getTable(PERSONS)
        .getMetadata()
        .add(column("samples").setType(REFBACK).setRefTable("Samples").setRefBack("person"));
    schema.getTable("Wards").insert(row(NAME, "w1", "open", true), row(NAME, "w2", "open", false));
    schema.getTable(PERSONS).insert(row(ID, "a", "old", true), row(ID, "b", "old", false));
    schema
        .getTable("Patients")
        .insert(row(ID, "c", "old", true, "ward", "w1"), row(ID, "d", "ward", "w2"));
    schema
        .getTable("Samples")
        .insert(
            row(ID, "s1", "person", "a"),
            row(ID, "s2", "person", "c"),
            row(ID, "s3", "person", "c"));
    return schema;
  }

  private static Schema createSubclassRecords() {
    database.becomeAdmin();
    database.dropSchemaIfExists(SUBCLASS_RECORDS);
    Schema schema = database.createSchema(SUBCLASS_RECORDS);
    schema.create(
        table(INSTRUMENTS, column(NAME).setPkey()),
        table("Sites", column(NAME).setPkey()),
        table(
            "Variables",
            column(NAME).setPkey(),
            column("instruments").setType(REF_ARRAY).setRefTable(INSTRUMENTS)),
        table("Participants", column(ID).setPkey()),
        table(
            "Records",
            column(ID).setPkey(),
            column("participant").setType(REF).setRefTable("Participants"),
            column("instrument").setType(REF).setRefTable(INSTRUMENTS)));
    schema.create(
        table("SiteRecords", column("site").setType(REF).setRefTable("Sites").setRequired(true))
            .setInheritName("Records"));
    schema
        .getTable("Participants")
        .getMetadata()
        .add(column("records").setType(REFBACK).setRefTable("Records").setRefBack("participant"));
    schema
        .getTable(INSTRUMENTS)
        .getMetadata()
        .add(
            column("variables")
                .setType(REFBACK)
                .setRefTable("Variables")
                .setRefBack("instruments"));
    schema.getTable(INSTRUMENTS).insert(row(NAME, "a"), row(NAME, "b"));
    schema.getTable("Sites").insert(row(NAME, "s1"));
    schema
        .getTable("Variables")
        .insert(row(NAME, "V1", "instruments", "a"), row(NAME, "V2", "instruments", "b"));
    schema.getTable("Participants").insert(row(ID, "P1"), row(ID, "P2"), row(ID, "P3"));
    schema.getTable("Records").insert(row(ID, "r1", "participant", "P1", "instrument", "a"));
    schema
        .getTable("SiteRecords")
        .insert(row(ID, "r2", "participant", "P2", "instrument", "b", "site", "s1"));
    return schema;
  }

  private static void assertStored(
      String key, Schema schema, String table, UnaryOperator<Query> build) {
    assertEquals(stored(key), build.apply(schema.groupBy(table)).retrieveJSON());
  }

  @Test
  void aRequiredRefOfASubclass_isAbsentForRowsOfTheBaseTable() {
    Schema schema = createSubclassRequired();
    assertStored(
        "aRequiredRefOfASubclass#1",
        schema,
        PERSONS,
        q -> q.select(s(COUNT), s("ward", s("open"))));
    assertStored(
        "aRequiredRefOfASubclass#2",
        schema,
        PERSONS,
        q -> q.select(s(COUNT), s("ward", s("open")), s(SAMPLES, s(COUNT))));
    assertStored(
        "aRequiredRefOfASubclass#3",
        schema,
        "Samples",
        q -> q.select(s(COUNT), s("person", s("ward", s("open")))));
    assertStored(
        "aRequiredRefOfASubclass#4",
        schema,
        PERSONS,
        q -> q.select(s(COUNT), s("ward", s("open"))).where(f("old", EQUALS, true)));
  }

  @Test
  void aListDimensionRequiredOnASubclass_isAbsentForRowsOfTheParentClass() {
    Schema schema = createSubclassRecords();
    assertStored(
        "aListDimensionRequiredOnASubclass",
        schema,
        "Participants",
        q ->
            q.select(
                s(COUNT),
                s("records", s("site", s(NAME)), s("instrument", s("variables", s(NAME))))));
  }

  @Test
  void orderByTheCountOfAnotherLinkedTable_ordersAndPagesTheGroups() {
    Schema schema = database.getSchema(CLINIC);
    String json =
        schema
            .groupBy(PATIENTS)
            .select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))
            .orderBy(orderBy("samples._count", Order.DESC))
            .limit(3)
            .offset(1)
            .retrieveJSON();
    assertEquals(
        "{\"Patients_groupBy\":[{\"_count\":1,\"alive\":false,\"samples\":{\"_count\":1,\"_sum\":{\"weight\":3},\"type\":null}},"
            + "{\"_count\":1,\"alive\":true,\"samples\":{\"_count\":1,\"_sum\":{\"weight\":5},\"type\":{\"name\":\"normal\"}}},"
            + "{\"_count\":1,\"alive\":false,\"samples\":null}]}",
        json);
  }
}
