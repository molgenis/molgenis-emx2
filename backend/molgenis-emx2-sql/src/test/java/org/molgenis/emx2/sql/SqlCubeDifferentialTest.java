package org.molgenis.emx2.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.BOOL_ARRAY;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.DECIMAL;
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

import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.TableType;
import org.molgenis.emx2.sql.SqlCubeQuery.Shape;

/**
 * Every cube runs twice, with the shape the engine picks and with the generic shape, on fixtures
 * that hold the counter-examples that broke earlier shapes. Both results must be identical.
 */
class SqlCubeDifferentialTest {

  private static final String BASE = SqlCubeDifferentialTest.class.getSimpleName();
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

  private static Database database;

  /** One cube: its schema, root, the shape the engine must pick, and how it is selected. */
  private record Case(
      String name, String schema, String root, Shape shape, UnaryOperator<Query> build) {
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
                column(AGE).setType(INT).setCubeBins("18,35"),
                column(DISEASE).setType(ONTOLOGY).setRefTable(DISEASES_TABLE),
                column(DISEASES).setType(ONTOLOGY_ARRAY).setRefTable(DISEASES_TABLE),
                column(WARD).setType(REF).setRefTable("Wards"),
                column(TAGS).setType(REF_ARRAY).setRefTable(TYPES),
                column("flags").setType(BOOL_ARRAY))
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
            column(SEEN).setType(DATE).setCubeBins("2020-04-01,2021-03-01"),
            column(RECEIVED).setType(DATE).setCubeBins("2 years"),
            column(DX).setType(ONTOLOGY).setRefTable(DISEASES_TABLE),
            column(DXS).setType(ONTOLOGY_ARRAY).setRefTable(DISEASES_TABLE),
            column(LABELS).setType(REF_ARRAY).setRefTable(TYPES)));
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

  private static Case clinic(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, CLINIC, PATIENTS, shape, build);
  }

  private static Case keys(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, KEYS, PATIENTS, shape, build);
  }

  private static Case variables(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, VARIABLES, PARTICIPANTS, shape, build);
  }

  private static Case composite(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, COMPOSITE, PARTICIPANTS, shape, build);
  }

  private static Case instruments(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, VARIABLES, INSTRUMENTS, shape, build);
  }

  private static Case compositeInstruments(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, COMPOSITE, INSTRUMENTS, shape, build);
  }

  private static Case childless(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, CHILDLESS, PATIENTS, shape, build);
  }

  private static Case shared(String name, Shape shape, UnaryOperator<Query> build) {
    return new Case(name, SHARED, PARTICIPANTS, shape, build);
  }

  static Stream<Case> cubes() {
    return Stream.of(
            soloCubes(),
            directAndGenericCubes(),
            branchCubes(),
            keyCubes(),
            variableCubes(),
            refbackArrayCubes(),
            arrayDimensionCubes(),
            impliedFilterCubes(),
            binCubes(),
            levelCubes(),
            expandedFilterCubes(),
            uniqueRowCubes())
        .flatMap(Arrays::stream);
  }

  private static Case[] soloCubes() {
    return new Case[] {
      clinic(
          "solo: roots per type, with a null type, orphans and an ancestor-only member",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "solo: type with a value of its own",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(MALIGNANT))))),
      clinic(
          "solo: sums and averages on the list, each value once",
          Shape.SOLO,
          q ->
              q.select(
                  s(COUNT),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(AVG, s("score")), s(TYPE, s(NAME))))),
      clinic(
          "solo: node filter on a ref of the list",
          Shape.SOLO,
          q ->
              q.select(
                  s(COUNT),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME))).where(f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "solo: top filter on a root column",
          Shape.SOLO,
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(ALIVE, EQUALS, true))),
      clinic(
          "solo: top filter through the list keeps every member",
          Shape.SOLO,
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, NORMAL))))),
      clinic(
          "solo: top filter and node filter together",
          Shape.SOLO,
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, NORMAL))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "solo: roots without a member through is_null on the list",
          Shape.SOLO,
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(SAMPLES, IS_NULL, true))),
      clinic(
          "solo: search",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))).search("P1")),
      clinic(
          "solo: order by count, limit and offset",
          Shape.SOLO,
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(2)
                  .offset(1)),
      clinic(
          "solo: order by a dimension of the list, descending",
          Shape.SOLO,
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .orderBy(orderBy("samples.type.name", Order.DESC))),
      clinic(
          "solo: year and array dimensions of the list, with duplicate elements",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(COLLECTED), s(MARKS)))),
      clinic(
          "solo: nested list below the list",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      new Case(
          "solo: root is the ancestor table",
          CLINIC,
          PERSONS,
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
    };
  }

  private static Case[] directAndGenericCubes() {
    return new Case[] {
      clinic("direct: the total only", Shape.DIRECT, q -> q.select(s(COUNT))),
      clinic(
          "direct: root dimensions through a bool and a ref",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(ALIVE), s(WARD, s(NAME)))),
      clinic(
          "direct: sums and averages on the root",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(ALIVE), s(SUM, s(AGE)), s(AVG, s(AGE)))),
      clinic(
          "generic: a ref_array with duplicate elements as a dimension",
          Shape.GENERIC,
          q -> q.select(s(COUNT), s(TAGS, s(COUNT), s(NAME)))),
      clinic(
          "generic: a bool_array with duplicate elements on the root",
          Shape.GENERIC,
          q -> q.select(s(COUNT), s("flags"))),
      clinic(
          "branch: ref_array and a list together",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(TAGS, s(NAME)), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
    };
  }

  private static Case[] branchCubes() {
    return new Case[] {
      clinic(
          "branch: root dimension next to a list",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "branch: nested lists with a root dimension",
          Shape.BRANCH,
          q ->
              q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      clinic(
          "branch: a ref below the list",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(MALIGNANT))))),
      clinic(
          "branch: measures on the list with a root dimension",
          Shape.BRANCH,
          q ->
              q.select(
                  s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))),
      clinic(
          "branch: node filter on the list with a root dimension",
          Shape.BRANCH,
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME))).where(f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "branch: top filter, order and limit with a root dimension",
          Shape.BRANCH,
          q ->
              q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(ALIVE, EQUALS, true))
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(3)),
      clinic(
          "branch: one list selected twice under aliases with two filters",
          Shape.BRANCH,
          q ->
              q.select(
                  s(COUNT),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                      .as("first")
                      .where(f(TYPE, f(NAME, EQUALS, TUMOUR))),
                  s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                      .as("second")
                      .where(f(TYPE, f(NAME, EQUALS, NORMAL))))),
      clinic(
          "branch: list without dimensions",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT)))),
      clinic(
          "branch: list that only holds measures",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(SAMPLES, s(SUM, s(WEIGHT))))),
      clinic(
          "branch: order by the count of a node with its own pass, limit and offset",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))
                  .orderBy(orderBy("samples._count", Order.DESC))
                  .limit(3)
                  .offset(1)),
      clinic(
          "branch: order by a root count, then a node count, then a dimension",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))
                  .orderBy(
                      orderBy(COUNT, Order.DESC, "samples._count", Order.ASC, ALIVE, Order.DESC))
                  .limit(4)
                  .offset(1)),
      clinic(
          "solo: nested list below a list that holds no dimension of its own",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(ALIQUOTS, s(COUNT), s(FROZEN))))),
    };
  }

  private static Case[] keyCubes() {
    return new Case[] {
      keys(
          "composite key solo: roots per type",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      keys(
          "composite key solo: order by count, limit and offset",
          Shape.SOLO,
          q ->
              q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(1)
                  .offset(2)),
      keys(
          "composite key solo: top filter and node filter",
          Shape.SOLO,
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, NORMAL))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      keys(
          "composite key solo: search",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))).search("P1")),
      keys(
          "composite key solo: sums",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))),
      keys(
          "branch: a node that only holds measures, next to a root dimension",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(SUM, s(WEIGHT)), s(AVG, s(WEIGHT))))),
      keys(
          "self reference solo: children of a patient",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(CHILDREN, s(COUNT), s(ALIVE)))),
      keys(
          "weighted: composite key list next to a root dimension",
          Shape.WEIGHTED,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
    };
  }

  private static Case[] variableCubes() {
    return new Case[] {
      variables("per variable: plain", Shape.PER_VARIABLE, q -> q.select(s(COUNT), variablesOf())),
      variables(
          "solo: level 2 on a dimension of a list that would otherwise be per variable",
          Shape.SOLO,
          q ->
              q.select(
                  s(COUNT),
                  s(
                      RECORDS,
                      s(PHASE, s(NAME)).level(2),
                      s(INSTRUMENT, s(VARIABLES_LIST, s(NAME)))))),
      variables(
          "per variable: root dimension",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), s(FEMALE), variablesOf())),
      variables(
          "per variable: top filter",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesOf()).where(f(FEMALE, EQUALS, true))),
      variables(
          "per variable: node filter on the records",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesOf().where(f(EVENT, EQUALS, "e1")))),
      variables(
          "per variable: node filter, top filter and root dimension",
          Shape.PER_VARIABLE,
          q ->
              q.select(s(COUNT), s(FEMALE), variablesOf().where(f(EVENT, EQUALS, "e1")))
                  .where(f(ID, EQUALS, "P1", "P2", "P6"))),
      variables(
          "per variable: order by count, limit and offset",
          Shape.PER_VARIABLE,
          q ->
              q.select(s(COUNT), variablesOf())
                  .orderBy(orderBy(COUNT, Order.DESC))
                  .limit(3)
                  .offset(1)),
      variables(
          "per variable: search",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesOf()).search("P6")),
      variables(
          "per variable: order by the variable, descending",
          Shape.PER_VARIABLE,
          q ->
              q.select(s(COUNT), variablesOf())
                  .orderBy(orderBy("records.instrument.variables.name", Order.DESC))),
      variables(
          "per variable: no total on the root",
          Shape.PER_VARIABLE,
          q -> q.select(s(FEMALE), variablesOf())),
      variables(
          "branch: sum on the root with the variables",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(SUM, s(AGE)), variablesOf())),
      variables(
          "solo: records with the instrument as dimension",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(RECORDS, s(COUNT), s(INSTRUMENT, s(NAME))))),
      variables(
          "branch: records with the instrument next to a root dimension",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(FEMALE), s(RECORDS, s(COUNT), s(INSTRUMENT, s(NAME))))),
      variables(
          "per variable, ref dimension: plain",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesByPhase())),
      variables(
          "per variable, ref dimension: node filter pins one value",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesByPhase().where(f(PHASE, f(NAME, EQUALS, "p1"))))),
      variables(
          "per variable, ref dimension: top filter and root dimension",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), s(FEMALE), variablesByPhase()).where(f(FEMALE, EQUALS, true))),
      variables(
          "per variable, ref dimension: top filter only",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesByPhase()).where(f(ID, EQUALS, "P1", "P3", "P5", "P6"))),
      variables(
          "per variable, ref dimension: top filter leaves out the roots with a member without ref",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesByPhase()).where(f(ID, EQUALS, "P1", "P2", "P6"))),
      variables(
          "per variable, ref dimension: top filter and node filter",
          Shape.PER_VARIABLE,
          q ->
              q.select(s(COUNT), variablesByPhase().where(f(PHASE, f(NAME, EQUALS, "p2"))))
                  .where(f(ID, EQUALS, "P1", "P2", "P3", "P6"))),
      variables(
          "a ref dimension that can be null leaves the per variable shape",
          Shape.SOLO,
          q -> q.select(s(COUNT), variablesByStage())),
      shared(
          "per variable, a resource column shared by the keys: plain",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesOf())),
      shared(
          "per variable, a resource column shared by the keys: top filter",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesOf()).where(f(FEMALE, EQUALS, true))),
      shared(
          "per variable, a resource column shared by the keys: root dimension",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), s(FEMALE), variablesOf())),
      composite(
          "per variable, composite keys: plain",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesOf())),
      composite(
          "per variable, composite keys: root dimension",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), s(FEMALE), variablesOf())),
      composite(
          "per variable, composite keys: top filter",
          Shape.PER_VARIABLE,
          q -> q.select(s(COUNT), variablesOf()).where(f(FEMALE, EQUALS, true))),
    };
  }

  private static Case[] refbackArrayCubes() {
    return new Case[] {
      instruments(
          "refback over a ref_array: members per root, a repeated element and roots without members",
          Shape.GENERIC,
          q -> q.select(s(COUNT), s(VARIABLES_LIST, s(COUNT), s(NAME)))),
      instruments(
          "refback over a ref_array: top filter and node filter",
          Shape.GENERIC,
          q ->
              q.select(
                      s(COUNT),
                      s(VARIABLES_LIST, s(COUNT), s(NAME)).where(f(NAME, EQUALS, "V1", "V4")))
                  .where(f(NAME, EQUALS, "a", "b", "c"))),
      compositeInstruments(
          "refback over a ref_array: a key column shared with the root key",
          Shape.GENERIC,
          q -> q.select(s(COUNT), s(VARIABLES_LIST, s(COUNT), s(NAME)))),
    };
  }

  private static Case[] arrayDimensionCubes() {
    return new Case[] {
      clinic(
          "branch: a ref_array dimension of the list, with repeated elements and empty arrays",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(LABELS, s(NAME))))),
      clinic(
          "solo: a ref_array dimension of the list, counted on its own",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(LABELS, s(COUNT), s(NAME))))),
      clinic(
          "branch: a ref_array whose term table is read for a value stays joined",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(LABELS, s(MALIGNANT))))),
      clinic(
          "direct: a ref_array with a node filter stays joined",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(TAGS, s(COUNT), s(NAME)).where(f(NAME, EQUALS, TUMOUR)))),
    };
  }

  private static Case[] binCubes() {
    return new Case[] {
      clinic(
          "direct: a number bin on the root",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(AGE), s(ALIVE))),
      clinic(
          "branch: a number bin on the root next to a list",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(AGE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "solo: a date boundary bin and a date period bin on the list",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(SEEN), s(RECEIVED)))),
      clinic(
          "branch: a date boundary bin on the list next to a root bin",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(AGE), s(SAMPLES, s(COUNT), s(SEEN)))),
      clinic(
          "branch: bins ordered descending with a limit",
          Shape.BRANCH,
          q ->
              q.select(s(COUNT), s(AGE), s(SAMPLES, s(COUNT), s(RECEIVED)))
                  .orderBy(orderBy(AGE, Order.DESC, "samples.received", Order.DESC))
                  .limit(4)),
    };
  }

  private static Case[] expandedFilterCubes() {
    return new Case[] {
      clinic(
          "expanded terms: top filter on an ontology_array",
          Shape.DIRECT,
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(f(DISEASES, MATCH_ANY_INCLUDING_CHILDREN, "heart", "diabetes"))),
      clinic(
          "expanded terms: top filter on an ontology, a term without children",
          Shape.DIRECT,
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(f(DISEASE, MATCH_ANY_INCLUDING_CHILDREN, "cardio", "hypertension"))),
      clinic(
          "expanded terms: a term the ontology does not hold matches nothing",
          Shape.DIRECT,
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(f(DISEASES, MATCH_ANY_INCLUDING_CHILDREN, "unknown"))),
      clinic(
          "expanded terms: nested filter below a list, and its node filter",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(DXS, MATCH_ANY_INCLUDING_CHILDREN, "cardio")))
                  .where(f(SAMPLES, f(DXS, MATCH_ANY_INCLUDING_CHILDREN, "cardio")))),
      clinic(
          "expanded terms: nested filter on an ontology below a list, only as a top filter",
          Shape.BRANCH,
          q ->
              q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))
                  .where(f(SAMPLES, f(DX, MATCH_ANY_INCLUDING_CHILDREN, "cardio")))),
      clinic(
          "foreign key: filter on the key of an ontology, and of a ref",
          Shape.DIRECT,
          q ->
              q.select(s(COUNT), s(ALIVE))
                  .where(
                      f(DISEASE, f(NAME, EQUALS, "cardio", "hypertension")),
                      f(WARD, f(NAME, EQUALS, "w1", "w2")))),
      clinic(
          "foreign key: not_equals keeps its lookup",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(ALIVE)).where(f(WARD, f(NAME, NOT_EQUALS, "w1")))),
      clinic(
          "foreign key: like keeps its lookup",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(ALIVE)).where(f(DISEASE, f(NAME, LIKE, "%hyp%")))),
      clinic(
          "foreign key: key filter below a list, equal to the top filter",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR, "orphanOnly"))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR, "orphanOnly"))))),
      clinic(
          "foreign key: a filter on another column of the referenced row keeps its lookup",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(MALIGNANT, EQUALS, true))))
                  .where(f(SAMPLES, f(TYPE, f(MALIGNANT, EQUALS, true))))),
    };
  }

  private static Case[] uniqueRowCubes() {
    return new Case[] {
      keys(
          "unique rows: composite key list with a measure",
          Shape.BRANCH,
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(AVG, s(WEIGHT)), s(TYPE, s(NAME))))),
      childless(
          "unique rows: members without a key of their own, a counted list below, several without it",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(ALIQUOTS, s(COUNT), s(FROZEN))))),
      clinic(
          "unique rows: list with a measure and a ref below it",
          Shape.BRANCH,
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(MALIGNANT))))),
      clinic(
          "unique rows: list with a measure and a list below it keeps its distinct",
          Shape.BRANCH,
          q ->
              q.select(
                  s(COUNT),
                  s(ALIVE),
                  s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(ALIQUOTS, s(FROZEN))))),
      clinic(
          "unique rows: a list that is not counted keeps its distinct",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(TYPE, s(NAME))))),
      clinic(
          "unique rows: list with a measure and an array value keeps its distinct",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(MARKS)))),
    };
  }

  private static Case[] levelCubes() {
    return new Case[] {
      clinic(
          "direct: level 2 on a ref of the root, with terms above and below it",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(DISEASE, s(NAME)).level(2))),
      clinic(
          "direct: level 1 on a ref of the root next to another ref",
          Shape.DIRECT,
          q -> q.select(s(COUNT), s(DISEASE, s(NAME)).level(1), s(WARD, s(NAME)))),
      clinic(
          "generic: level 2 on an ontology_array of the root, two terms under one ancestor",
          Shape.GENERIC,
          q -> q.select(s(COUNT), s(DISEASES, s(NAME)).level(2))),
      clinic(
          "generic: level 2 on a filtered ontology_array stays joined and counts a root once",
          Shape.GENERIC,
          q ->
              q.select(
                  s(COUNT),
                  s(DISEASES, s(COUNT), s(NAME))
                      .level(2)
                      .where(f(NAME, EQUALS, "arrhythmia", "hypertension")))),
      clinic(
          "branch: level 2 on the root next to a list",
          Shape.BRANCH,
          q ->
              q.select(
                  s(COUNT), s(DISEASE, s(NAME)).level(2), s(SAMPLES, s(COUNT), s(TYPE, s(NAME))))),
      clinic(
          "solo: level 2 on a ref of the list",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(DX, s(NAME)).level(2)))),
      clinic(
          "solo: level 2 on an ontology_array of the list, read for its label only",
          Shape.SOLO,
          q -> q.select(s(COUNT), s(SAMPLES, s(COUNT), s(DXS, s(COUNT), s(NAME)).level(2)))),
      clinic(
          "branch: level 2 on an ontology_array of the list with a root dimension",
          Shape.BRANCH,
          q -> q.select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(DXS, s(NAME)).level(2)))),
    };
  }

  private static Case[] impliedFilterCubes() {
    return new Case[] {
      clinic(
          "solo: node filter equal to the top filter",
          Shape.SOLO,
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "solo: node filter equal to the top filter, and another top filter on the root",
          Shape.SOLO,
          q ->
              q.select(
                      s(COUNT),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(ID, EQUALS, "P1", "P3"), f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "branch: node filter equal to the top filter",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "branch: node filter equal to the top filter, and another top filter on the root",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(ID, EQUALS, "P1", "P3"), f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      clinic(
          "branch: node filter narrower than the top filter keeps the roots without a match",
          Shape.BRANCH,
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, NORMAL))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR, NORMAL))))),
      clinic(
          "branch: one list under two aliases, only the first equal to the top filter",
          Shape.BRANCH,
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
          "weighted: composite key list, node filter equal to the top filter",
          Shape.WEIGHTED,
          q ->
              q.select(
                      s(COUNT),
                      s(ALIVE),
                      s(SAMPLES, s(COUNT), s(TYPE, s(NAME)))
                          .where(f(TYPE, f(NAME, EQUALS, TUMOUR))))
                  .where(f(SAMPLES, f(TYPE, f(NAME, EQUALS, TUMOUR))))),
      variables(
          "per variable: node filter equal to the top filter",
          Shape.PER_VARIABLE,
          q ->
              q.select(s(COUNT), variablesOf().where(f(EVENT, EQUALS, "e1")))
                  .where(f(RECORDS, f(EVENT, EQUALS, "e1")))),
    };
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cubes")
  void engineShapeAndGenericShapeGiveTheSameGroups(Case cube) {
    Schema schema = database.getSchema(cube.schema());
    SqlCubeQuery engine = (SqlCubeQuery) cube.build().apply(schema.cube(cube.root()));
    SqlCubeQuery forced = ((SqlCubeQuery) cube.build().apply(schema.cube(cube.root()))).generic();
    assertEquals(forced.retrieveJSON(), engine.retrieveJSON());
    assertEquals(cube.shape(), engine.shape());
    assertEquals(Shape.GENERIC, forced.shape());
  }

  @Test
  void orderByTheCountOfAnotherNode_ordersAndPagesTheGroups() {
    Schema schema = database.getSchema(CLINIC);
    String json =
        schema
            .cube(PATIENTS)
            .select(s(COUNT), s(ALIVE), s(SAMPLES, s(COUNT), s(SUM, s(WEIGHT)), s(TYPE, s(NAME))))
            .orderBy(orderBy("samples._count", Order.DESC))
            .limit(3)
            .offset(1)
            .retrieveJSON();
    assertEquals(
        "{\"Patients_cube\":[{\"_count\":1,\"alive\":false,\"samples\":{\"_count\":1,\"_sum\":{\"weight\":3},\"type\":null}},"
            + "{\"_count\":1,\"alive\":true,\"samples\":{\"_count\":1,\"_sum\":{\"weight\":5},\"type\":{\"name\":\"normal\"}}},"
            + "{\"_count\":1,\"alive\":false,\"samples\":null}]}",
        json);
  }

  @Test
  void everyShapeTheEngineCanChooseHasACube() {
    Set<Shape> covered =
        cubes()
            .map(Case::shape)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(Shape.class)));
    assertEquals(EnumSet.allOf(Shape.class), covered);
  }
}
