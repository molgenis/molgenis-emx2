package org.molgenis.emx2.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.FilterBean.f;
import static org.molgenis.emx2.Operator.EQUALS;
import static org.molgenis.emx2.TableMetadata.table;
import static org.molgenis.emx2.sql.SqlDatabase.ADMIN_USER;

import htsjdk.samtools.util.BlockCompressedOutputStream;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Privileges;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.Table;
import org.molgenis.emx2.TablePermission;
import org.molgenis.emx2.Username;
import org.molgenis.emx2.datamodels.DataModels;

class VcfApiTest extends ApiTestBase {

  private static final String SCHEMA_NAME = VcfApiTest.class.getSimpleName();
  private static final String SCHEMA_WITHOUT_BETA = SCHEMA_NAME + "_plain";
  private static final String VCF_PATH = "/" + SCHEMA_NAME + "/api/vcf";
  private static final String OBSERVED = "Variant observations";
  private static final String VARIANTS = "Genomic variants";
  private static final String SAMPLES = "Samples";
  private static final String EXPERIMENTS = "Experiments";
  private static final String INDIVIDUALS = "Individuals";
  private static final String ID = "id";
  private static final String EXPERIMENTS_COLUMN = "experiments";
  private static final String VARIANT = "variant";
  private static final String MESSAGE = "message";
  private static final String ADDED = "added";
  private static final String UPDATED = "updated";
  private static final String SKIPPED = "skipped";
  private static final String GRCH38 = "##reference=file:///ref/GRCh38.fa\n";
  private static final String GT_DP = "GT:DP";
  private static final String GT_FT = "GT:FT";
  private static final Username VIEWER = new Username("VcfApiTestViewer");
  private static final Username NO_SAMPLES = new Username("VcfApiTestNoSamples");
  private static final Username EDITOR = new Username("VcfApiTestEditor");
  private static final Username NO_VARIANTS = new Username("VcfApiTestNoVariants");
  private static final Username SITES_ONLY = new Username("VcfApiTestSitesOnly");

  private static final String HEADER =
      """
      ##fileformat=VCFv4.2
      ##FILTER=<ID=PASS,Description="All filters passed">
      ##FILTER=<ID=LowQual,Description="Low quality">
      ##FILTER=<ID=LowDepth,Description="Low depth">
      ##FILTER=<ID=LowDP,Description="Low sample depth">
      ##FORMAT=<ID=GT,Number=1,Type=String,Description="Genotype">
      ##FORMAT=<ID=DP,Number=1,Type=Integer,Description="Read depth">
      ##FORMAT=<ID=FT,Number=1,Type=String,Description="Sample filter">
      """;
  private static final String COLUMNS = "#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\tFORMAT";

  @BeforeAll
  static void setupSchema() {
    login(ADMIN_USER, ADMIN_USER.value());
    database.becomeAdmin();
    database.dropSchemaIfExists(SCHEMA_NAME);
    database.dropSchemaIfExists(SCHEMA_WITHOUT_BETA);
    DataModels.Profile.PATIENT_REGISTRY_BETA
        .getImportTask(database, SCHEMA_NAME, SCHEMA_NAME, false)
        .run();
    DataModels.Profile.PATIENT_REGISTRY
        .getImportTask(database, SCHEMA_WITHOUT_BETA, SCHEMA_WITHOUT_BETA, false)
        .run();
    database.setUserPassword(VIEWER, VIEWER.value());
    database.setUserPassword(EDITOR, EDITOR.value());
    database.getSchema(SCHEMA_NAME).addMember(VIEWER, Privileges.VIEWER.toString());
    database.getSchema(SCHEMA_NAME).addMember(EDITOR, Privileges.EDITOR.toString());
  }

  @BeforeEach
  void asAdmin() {
    login(ADMIN_USER, ADMIN_USER.value());
  }

  @Test
  void schemaThatLacksATableOrColumnTheImportReadsGetsAnErrorThatNamesIt() {
    List<List<String>> cases =
        List.of(
            List.of(OBSERVED, VARIANTS, SAMPLES),
            List.of(OBSERVED, VARIANTS, SAMPLES, EXPERIMENTS),
            List.of(OBSERVED, VARIANTS, EXPERIMENTS));
    List<String> expected = List.of("table 'Samples'", "column 'individuals'", "table 'Samples'");
    for (int i = 0; i < cases.size(); i++) {
      String name = SCHEMA_NAME + "_odd" + i;
      database.dropSchemaIfExists(name);
      Schema odd = database.createSchema(name);
      for (String table : cases.get(i)) {
        odd.create(table(table, column(ID).setPkey()));
      }

      Response response =
          given()
              .sessionId(sessionId)
              .body(vcf("Odd", record("19", 100, "T", "C", "PASS", GT_DP, "0/1:22")))
              .when()
              .post("/" + name + "/api/vcf");

      assertEquals(400, response.getStatusCode(), name + response.asString());
      assertTrue(response.asString().contains(expected.get(i)), response.asString());
      assertTrue(!response.asString().contains("NullPointer"), response.asString());
    }
  }

  @Test
  void answerHoldsMessageAndTheThreeCounts() {
    fixture("Answer", 1);

    Response response = post(vcf("Answer", record("19", 100, "T", "C", "PASS", GT_DP, "0/1:22")));

    assertEquals(200, response.getStatusCode());
    assertEquals(
        Set.of(MESSAGE, ADDED, UPDATED, SKIPPED), response.jsonPath().getMap("$").keySet());
    assertEquals(1, response.jsonPath().getInt(ADDED));
    assertEquals(0, response.jsonPath().getInt(UPDATED));
    assertEquals(0, response.jsonPath().getInt(SKIPPED));
  }

  @Test
  void columnNameIsTheSampleId_andAnUnknownSampleIsNamedAndNothingIsLoaded() {
    fixture("Known", 1);
    String text =
        HEADER
            + GRCH38
            + COLUMNS
            + "\tKnown\tNoSuchSample\n"
            + record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5", "0/0:5")
            + "\n";

    Response response = post(text);

    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains("NoSuchSample"), response.asString());
    assertEquals(List.of(), observed("Known"));
  }

  @Test
  void sampleInNormalSampleGetsNoRows_andIsNamedWhenItIsNoColumn() {
    fixture("Tumour", 1);
    fixture("Normal", 1);
    String tumourFile =
        HEADER
            + GRCH38
            + "##normal_sample=Normal\n"
            + COLUMNS
            + "\tTumour\tNormal\n"
            + record("19", 100, "G", "C", "PASS", GT_DP, "0/1:10", "0/1:10")
            + "\n";
    String ghostFile = tumourFile.replace("##normal_sample=Normal", "##normal_sample=Ghost");

    Response tumour = post(tumourFile);
    Response ghost = post(ghostFile);

    assertEquals(200, tumour.getStatusCode());
    assertEquals(1, tumour.jsonPath().getInt(ADDED));
    assertEquals(List.of("19:100:G>C|heterozygous|10|PASS"), observed("Tumour"));
    assertEquals(List.of(), observed("Normal"));
    assertEquals(400, ghost.getStatusCode());
    assertTrue(ghost.asString().contains("Ghost"), ghost.asString());
  }

  @Test
  void personComesFromTheSample_andNoneOrSeveralIsRefused() {
    database.getSchema(SCHEMA_NAME).getTable(INDIVIDUALS).insert(row("PersA"), row("PersB"));
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.getTable(SAMPLES).insert(row("NoPerson"));
    schema
        .getTable(SAMPLES)
        .insert(row("TwoPersons").setStringArray("individuals", "PersA", "PersB"));
    schema.getTable(EXPERIMENTS).insert(row("NoPersonE").setString("sample", "NoPerson"));
    schema.getTable(EXPERIMENTS).insert(row("TwoPersonsE").setString("sample", "TwoPersons"));

    Response none = post(vcf("NoPerson", record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")));
    Response several = post(vcf("TwoPersons", record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")));

    assertEquals(400, none.getStatusCode());
    assertTrue(none.asString().contains("NoPerson"), none.asString());
    assertEquals(400, several.getStatusCode());
    assertTrue(several.asString().contains("TwoPersons"), several.asString());
    assertEquals(List.of(), observed("NoPerson"));
    assertEquals(List.of(), observed("TwoPersons"));
  }

  @Test
  void experimentIsTheOneOfTheSample_orTheOneThatTheSenderNames() {
    fixture("ExNone", 0);
    fixture("ExMany", 2);
    fixture("ExOne", 1);
    fixture("ExOther", 1);
    fixture("ExPair", 1);
    String record = record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5");
    String pair =
        HEADER
            + GRCH38
            + COLUMNS
            + "\tExOne\tExPair\n"
            + record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5", "0/1:5")
            + "\n";

    Response none = post(vcf("ExNone", record));
    Response manyUnnamed = post(vcf("ExMany", record));
    Response manyNamed = post(vcf("ExMany", record), Map.of("experiment", "ExMany_E2"));
    Response strangerNamed = post(vcf("ExOne", record), Map.of("experiment", "ExOther_E1"));
    Response pairNamed = post(pair, Map.of("experiment", "ExOne_E1"));
    Response one = post(vcf("ExOne", record));

    assertEquals(400, none.getStatusCode());
    assertTrue(none.asString().contains("ExNone"), none.asString());
    assertEquals(400, manyUnnamed.getStatusCode());
    assertTrue(manyUnnamed.asString().contains("ExMany"), manyUnnamed.asString());
    assertEquals(200, manyNamed.getStatusCode());
    assertEquals(List.of("ExMany_E2"), experimentsOf("ExMany"));
    assertEquals(400, strangerNamed.getStatusCode());
    assertTrue(strangerNamed.asString().contains("ExOther_E1"), strangerNamed.asString());
    assertEquals(400, pairNamed.getStatusCode());
    assertEquals(200, one.getStatusCode());
    assertEquals(List.of("ExOne_E1"), experimentsOf("ExOne"));
    assertEquals(List.of(), observed("ExPair"));
  }

  @Test
  void rowThatExistsIsUpdated_andRowsThatTheFileDoesNotNameStay() {
    fixture("Twice", 1);
    String first =
        vcf(
            "Twice",
            record("19", 100, "T", "C", "PASS", GT_DP, "0/1:20"),
            record("19", 200, "A", "G", "LowQual", GT_DP, "0/1:30"),
            record("19", 300, "C", "T", "PASS", GT_DP, "1/1:40"));
    String changed =
        vcf(
            "Twice",
            record("19", 100, "T", "C", "PASS", GT_DP, "1/1:21"),
            record("19", 200, "A", "G", "PASS", GT_DP, "0/1:."),
            record("19", 400, "G", "A", "PASS", GT_DP, "0/1:50"));

    Response load = post(first);
    Response reload = post(first);
    Response change = post(changed);

    assertEquals(3, load.jsonPath().getInt(ADDED));
    assertEquals(0, reload.jsonPath().getInt(ADDED));
    assertEquals(3, reload.jsonPath().getInt(UPDATED));
    assertEquals(1, change.jsonPath().getInt(ADDED));
    assertEquals(2, change.jsonPath().getInt(UPDATED));
    assertEquals(
        List.of(
            "19:100:T>C|homozygous|21|PASS",
            "19:200:A>G|heterozygous|null|PASS",
            "19:300:C>T|homozygous|40|PASS",
            "19:400:G>A|heterozygous|50|PASS"),
        observed("Twice"));
  }

  @Test
  void rowIsFoundByPersonVariantAndSample_soAnotherSampleGivesANewRowAndAnotherExperimentIsAdded() {
    fixture("FindA", 1);
    fixture("FindB", 2);
    String record = record("19", 100, "T", "C", "PASS", GT_DP, "0/1:20");

    post(vcf("FindA", record));
    post(vcf("FindB", record), Map.of("experiment", "FindB_E1"));
    Response otherExperiment = post(vcf("FindB", record), Map.of("experiment", "FindB_E2"));
    Response sameExperiment = post(vcf("FindB", record), Map.of("experiment", "FindB_E2"));

    assertEquals(0, otherExperiment.jsonPath().getInt(ADDED));
    assertEquals(1, otherExperiment.jsonPath().getInt(UPDATED));
    assertEquals(0, sameExperiment.jsonPath().getInt(ADDED));
    assertEquals(1, sameExperiment.jsonPath().getInt(UPDATED));
    assertEquals(1, rows("FindA").size());
    assertEquals(List.of("FindB_E1", "FindB_E2"), experimentsOf("FindB"));
  }

  @Test
  void rowOfAnotherPersonWithTheSameVariantAndSampleIsNotUpdated() {
    fixture("Owner", 1);
    fixture("Other", 1);
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.getTable(VARIANTS).insert(row("GRCh38:19:640100:T:C"));
    schema
        .getTable(OBSERVED)
        .insert(
            new Row()
                .setString("individual", "Other")
                .setString(VARIANT, "GRCh38:19:640100:T:C")
                .setString("sample", "Owner")
                .setString("zygosity", "homozygous"));

    Response response = post(vcf("Owner", record("19", 640100, "T", "C", "PASS", GT_DP, "0/1:20")));

    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals(1, response.jsonPath().getInt(ADDED));
    assertEquals(0, response.jsonPath().getInt(UPDATED));
    List<Row> stored = rows("Owner");
    assertEquals(2, stored.size());
    assertEquals(
        "homozygous",
        stored.stream()
            .filter(row -> "Other".equals(row.getString("individual")))
            .findFirst()
            .orElseThrow()
            .getString("zygosity"));
  }

  @Test
  void fileWithoutSampleColumnsLoadsOnlyVariantRows_andALoadOfTheSameFileAddsNone() {
    long observationsBefore =
        database.getSchema(SCHEMA_NAME).getTable(OBSERVED).retrieveRows().size();
    String text =
        HEADER
            + GRCH38
            + "#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\n"
            + "19\t610100\t.\tT\tC,G\t50\tPASS\t.\n"
            + "19\t610200\t.\tA\t<DEL>\t50\tPASS\t.\n"
            + "chr19\t610300\t.\tACG\tA\t50\tLowQual\t.\n";

    Response first = post(text);
    Response second = post(text);

    assertEquals(200, first.getStatusCode(), first.asString());
    assertEquals(3, first.jsonPath().getInt(ADDED));
    assertEquals(0, first.jsonPath().getInt(UPDATED));
    assertEquals(1, first.jsonPath().getInt(SKIPPED));
    assertTrue(first.jsonPath().getString(MESSAGE).contains("variants"), first.asString());
    assertEquals(0, second.jsonPath().getInt(ADDED));
    assertEquals(0, second.jsonPath().getInt(UPDATED));
    assertEquals(4, second.jsonPath().getInt(SKIPPED));
    assertEquals("T", variantRow("GRCh38:19:610100:T:C").getString("reference allele"));
    assertEquals("G", variantRow("GRCh38:19:610100:T:G").getString("alternate allele"));
    assertEquals("A", variantRow("GRCh38:19:610300:ACG:A").getString("alternate allele"));
    assertEquals(
        observationsBefore,
        database.getSchema(SCHEMA_NAME).getTable(OBSERVED).retrieveRows().size());
  }

  @Test
  void fileWithoutSampleColumnsNeedsOnlyInsertOnVariants_andAFileWithSamplesNeedsMore() {
    fixture("SitesRights", 1);
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.createRole("VcfSitesOnlyRole");
    schema.grant("VcfSitesOnlyRole", new TablePermission(VARIANTS).select(true).insert(true));
    database.setUserPassword(SITES_ONLY, SITES_ONLY.value());
    schema.addMember(SITES_ONLY, "VcfSitesOnlyRole");
    login(SITES_ONLY, SITES_ONLY.value());
    String sites =
        HEADER
            + GRCH38
            + "#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\n"
            + "19\t620100\t.\tT\tC\t50\tPASS\t.\n";

    Response siteOnly = post(sites);
    Response withSamples =
        post(vcf("SitesRights", record("19", 620200, "T", "C", "PASS", GT_DP, "0/1:20")));

    assertEquals(200, siteOnly.getStatusCode(), siteOnly.asString());
    assertEquals(1, siteOnly.jsonPath().getInt(ADDED));
    assertEquals(400, withSamples.getStatusCode(), withSamples.asString());
    assertTrue(withSamples.asString().contains(OBSERVED), withSamples.asString());
    assertEquals(List.of(), observed("SitesRights"));
  }

  @Test
  void sampleColumnsMatchOnOneIdColumnForTheWholeFile_andNeverOnAMixOfColumns() {
    fixtureWithIds("MatchIdA", "LocalA");
    fixtureWithIds("MatchIdB", "LocalB");
    fixtureWithIds("MatchIdC", "LocalA");
    fixtureWithIds("MatchIdD", "LocalD");
    fixtureWithIds("MatchIdE", "LocalE");

    Response byLocalId = post(twoSamples("LocalD", "LocalE", 100));
    Response byId = post(twoSamples("MatchIdA", "MatchIdB", 200));
    Response mixed = post(twoSamples("MatchIdA", "LocalB", 300));
    Response ambiguous = post(twoSamples("LocalA", "LocalB", 400));

    assertEquals(200, byLocalId.getStatusCode(), byLocalId.asString());
    assertEquals(2, byLocalId.jsonPath().getInt(ADDED));
    assertEquals(List.of("19:100:A>G|heterozygous|5|PASS"), observed("MatchIdD"));
    assertEquals(200, byId.getStatusCode(), byId.asString());
    assertEquals(List.of("19:200:A>G|heterozygous|5|PASS"), observed("MatchIdA"));
    assertEquals(List.of("19:200:A>G|heterozygous|5|PASS"), observed("MatchIdB"));
    assertEquals(400, mixed.getStatusCode(), mixed.asString());
    assertTrue(mixed.asString().contains("id: no sample for [LocalB]"), mixed.asString());
    assertTrue(
        mixed.asString().contains("local sample id: no sample for [MatchIdA]"), mixed.asString());
    assertEquals(400, ambiguous.getStatusCode(), ambiguous.asString());
    assertTrue(
        ambiguous.asString().contains("local sample id: several samples for [LocalA]"),
        ambiguous.asString());
    assertEquals(1, observed("MatchIdA").size());
    assertEquals(List.of(), observed("MatchIdC"));
  }

  @Test
  void twoSampleColumnsThatMatchOneSample_areRefusedWithBothNamesAndTheSample() {
    fixtureWithIds("TwinSample", "TwinA", "TwinB");

    Response response = post(twoSamples("TwinA", "TwinB", 150));

    assertEquals(400, response.getStatusCode(), response.asString());
    assertTrue(response.asString().contains("TwinA and TwinB both match sample TwinSample"));
    assertEquals(List.of(), observed("TwinSample"));
  }

  @Test
  void fileWhoseOnlySampleIsTheNormalSample_isRefused() {
    fixture("OnlyNormal", 1);
    String text =
        HEADER
            + "##normal_sample=OnlyNormal\n"
            + GRCH38
            + COLUMNS
            + "\tOnlyNormal\n"
            + record("19", 660100, "T", "C", "PASS", GT_DP, "0/1:20")
            + "\n";

    Response response = post(text);

    assertEquals(400, response.getStatusCode(), response.asString());
    assertTrue(response.asString().contains("only sample of the file is the ##normal_sample"));
    assertEquals(List.of(), observed("OnlyNormal"));
  }

  @Test
  void aVariantRepeatedInAFileWithoutSamples_isSkippedWithinAndAcrossBatches() {
    StringBuilder text = new StringBuilder(HEADER + GRCH38);
    text.append("#CHROM\tPOS\tID\tREF\tALT\tQUAL\tFILTER\tINFO\n");
    text.append("19\t670100\t.\tT\tC\t50\tPASS\t.\n");
    text.append("19\t670100\t.\tT\tC\t50\tPASS\t.\n");
    for (int i = 0; i < 1100; i++) {
      text.append("19\t").append(680000 + i).append("\t.\tT\tC\t50\tPASS\t.\n");
    }
    text.append("19\t670100\t.\tT\tC\t50\tPASS\t.\n");

    Response response = post(text.toString());

    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals(1101, response.jsonPath().getInt(ADDED));
    assertEquals(2, response.jsonPath().getInt(SKIPPED));
  }

  @Test
  void loadMakesTheVariantRowOnceAndListsEveryCarrier() {
    fixture("CarrierA", 1);
    fixture("CarrierB", 1);
    Table variants = database.getSchema(SCHEMA_NAME).getTable(VARIANTS);
    String text =
        HEADER
            + GRCH38
            + COLUMNS
            + "\tCarrierA\tCarrierB\n"
            + record("chr19", 70100, "T", "C", "PASS", GT_DP, "0/1:20", "1/1:30")
            + "\n"
            + record("19", 70200, "ACG", "A", "PASS", GT_DP, "0/1:20", "0/0:30")
            + "\n";

    Response first = post(text);
    int variantsAfterFirst = variants.retrieveRows().size();
    Response second = post(text);

    assertEquals(3, first.jsonPath().getInt(ADDED));
    assertEquals(3, second.jsonPath().getInt(UPDATED));
    assertEquals(variantsAfterFirst, variants.retrieveRows().size());
    Row snv = variantRow("GRCh38:19:70100:T:C");
    assertEquals("GRCh38", snv.getString("genomic assembly id"));
    assertEquals("19", snv.getString("chromosome"));
    assertEquals(70100L, snv.getLong("start position"));
    assertEquals("T", snv.getString("reference allele"));
    assertEquals("C", snv.getString("alternate allele"));
    assertEquals(2, snv.getStringArray("carriers.sample").length);
    assertEquals(1, variantRow("GRCh38:19:70200:ACG:A").getStringArray("carriers.sample").length);
  }

  @Test
  void variantRowThatExistsIsNotChangedByALoad() {
    fixture("Curated", 1);
    database
        .getSchema(SCHEMA_NAME)
        .getTable(VARIANTS)
        .insert(row("GRCh38:19:70300:T:C").setString("variant effect type", "benign"));

    Response response =
        post(vcf("Curated", record("19", 70300, "T", "C", "PASS", GT_DP, "0/1:20")));

    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals("benign", variantRow("GRCh38:19:70300:T:C").getString("variant effect type"));
    assertEquals(1, variantRow("GRCh38:19:70300:T:C").getStringArray("carriers.sample").length);
  }

  @Test
  void twoLoadsAtOnceThatShareNewVariantsBothSucceedAndEachVariantRowExistsOnce() throws Exception {
    int count = 6000;
    fixture("RaceA", 1);
    fixture("RaceB", 1);
    CyclicBarrier start = new CyclicBarrier(2);
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      Future<Response> first = pool.submit(() -> postAfter(start, raceFile("RaceA", count)));
      Future<Response> second = pool.submit(() -> postAfter(start, raceFile("RaceB", count)));
      Response a = first.get();
      Response b = second.get();

      assertEquals(200, a.getStatusCode(), a.asString());
      assertEquals(200, b.getStatusCode(), b.asString());
    }
    assertEquals(count, rows("RaceA").size());
    assertEquals(count, rows("RaceB").size());
    Object[] ids =
        java.util.stream.IntStream.range(0, count)
            .mapToObj(i -> "GRCh38:19:" + (800000 + i) + ":A:C")
            .toArray();
    List<Row> stored =
        database.getSchema(SCHEMA_NAME).getTable(VARIANTS).where(f(ID, EQUALS, ids)).retrieveRows();
    assertEquals(count, stored.size());
    assertEquals(count, stored.stream().map(row -> row.getString(ID)).distinct().count());
    assertEquals(2, variantRow("GRCh38:19:800000:A:C").getStringArray("carriers.sample").length);
  }

  private static Response postAfter(CyclicBarrier start, String text) throws Exception {
    start.await();
    return post(text);
  }

  private static String raceFile(String sample, int count) {
    StringBuilder text = new StringBuilder(HEADER + GRCH38 + COLUMNS + "\t" + sample + "\n");
    for (int i = 0; i < count; i++) {
      text.append(record("19", 800000L + i, "A", "C", "PASS", GT_DP, "0/1:20")).append("\n");
    }
    return text.toString();
  }

  @Test
  void alleleOfFiftyBasesIsWrittenInFullInTheVariantIdAndOneOfFiftyOneIsHashed() {
    fixture("Edge", 1);
    String fifty = "C".repeat(50);
    String fiftyOne = "C".repeat(51);
    String text =
        vcf(
            "Edge",
            record("19", 60100, "A", "A" + fifty.substring(1), "PASS", GT_DP, "0/1:20"),
            record("19", 60200, "A", "A" + fiftyOne.substring(1), "PASS", GT_DP, "0/1:20"));

    Response response = post(text);

    assertEquals(200, response.getStatusCode(), response.asString());
    List<String> ids = rows("Edge").stream().map(row -> row.getString(VARIANT)).sorted().toList();
    assertEquals("GRCh38:19:60100:A:A" + fifty.substring(1), ids.get(0));
    assertTrue(ids.get(1).matches("GRCh38:19:60200:A:51bp-[0-9a-f]{16}"), ids.get(1));
  }

  @Test
  void userWithoutInsertOnGenomicVariantsIsRefusedBeforeTheBodyIsRead() {
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.createRole("VcfNoVariantsRole");
    schema.grant(
        "VcfNoVariantsRole", new TablePermission(OBSERVED).select(true).insert(true).update(true));
    schema.grant("VcfNoVariantsRole", new TablePermission(VARIANTS).select(true));
    database.setUserPassword(NO_VARIANTS, NO_VARIANTS.value());
    schema.addMember(NO_VARIANTS, "VcfNoVariantsRole");
    login(NO_VARIANTS, NO_VARIANTS.value());

    Response response = post("this is not a vcf file".getBytes(StandardCharsets.UTF_8));

    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains(VARIANTS), response.asString());
    assertTrue(response.asString().contains("insert"), response.asString());
  }

  @Test
  void longAlleleThatDoesNotRepeatIsFoundInFull_notThroughItsName() {
    fixture("Long", 1);
    String prefix = randomBases(new Random(7), 4990);
    String altOne = "A" + prefix + "AAAAAAAAAA";
    String altTwo = "A" + prefix + "CCCCCCCCCC";
    String text =
        vcf(
            "Long",
            record("19", 100, "A", altOne, "PASS", GT_DP, "0/1:20"),
            record("19", 100, "A", altTwo, "PASS", GT_DP, "0/1:20"));

    Response first = post(text);
    Response second = post(text);

    assertEquals(2, first.jsonPath().getInt(ADDED));
    assertEquals(2, second.jsonPath().getInt(UPDATED));
    List<Row> stored = rows("Long");
    assertEquals(2, stored.size());
    List<String> variantIds = stored.stream().map(row -> row.getString(VARIANT)).toList();
    assertEquals(
        Set.of(altOne, altTwo),
        variantIds.stream()
            .map(id -> variantRow(id).getString("alternate allele"))
            .collect(Collectors.toSet()));
    assertEquals(2, Set.copyOf(variantIds).size());
    for (String variantId : variantIds) {
      assertTrue(variantId.matches("GRCh38:19:100:A:5001bp-[0-9a-f]{16}"), variantId);
    }
  }

  @Test
  void severalVariantsInOneRecordAreSplitAndStoredInTheirShortestForm() {
    fixture("Split", 1);
    String text =
        vcf(
            "Split",
            record("chr19", 1000, "G", "A,T", "PASS", GT_DP, "1/2:11"),
            record("19", 3000, "CA", "CTA", "PASS", GT_DP, "0/1:8"),
            record("19", 4000, "ACG", "A", "PASS", GT_DP, "0/1:8"),
            record("19", 5000, "ACGT", "AGGT", "PASS", GT_DP, "1/1:7"),
            record("19", 5500, "GCA", "GCTA", "PASS", GT_DP, "0/1:8"));

    Response response = post(text);

    assertEquals(200, response.getStatusCode());
    assertEquals(
        List.of(
            "19:1000:G>A|heterozygous|11|PASS",
            "19:1000:G>T|heterozygous|11|PASS",
            "19:3000:C>CT|heterozygous|8|PASS",
            "19:4000:ACG>A|heterozygous|8|PASS",
            "19:5001:C>G|homozygous|7|PASS",
            "19:5501:C>CT|heterozygous|8|PASS"),
        observed("Split"));
  }

  @Test
  void starSymbolicAndUnlistedChromosomesAreSkippedAndCounted() {
    fixture("Skip", 1);
    String text =
        vcf(
            "Skip",
            record("19", 100, "A", "G,*", "PASS", GT_DP, "1/2:5"),
            record("19", 200, "A", "<DEL>", "PASS", GT_DP, "0/1:5"),
            record("chrEBV", 300, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("chrUn_KI270742v1", 400, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("19", 500, "A", "G", "PASS", GT_DP, "0/1:5"));

    Response response = post(text);

    assertEquals(200, response.getStatusCode());
    assertEquals(2, response.jsonPath().getInt(ADDED));
    assertEquals(4, response.jsonPath().getInt(SKIPPED));
    assertEquals(
        List.of("19:100:A>G|heterozygous|5|PASS", "19:500:A>G|heterozygous|5|PASS"),
        observed("Skip"));
  }

  @Test
  void mitochondrialContigsChrMMAndMtLoadAsTheSameChromosomeMt() {
    fixture("Mito", 1);
    String text =
        vcf(
            "Mito",
            record("chrM", 100, "A", "G", "PASS", GT_DP, "1/1:5"),
            record("M", 200, "A", "G", "PASS", GT_DP, "1/1:5"),
            record("MT", 300, "A", "G", "PASS", GT_DP, "1/1:5"),
            record("chrmt", 400, "A", "G", "PASS", GT_DP, "1/1:5"));

    Response response = post(text);

    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals(4, response.jsonPath().getInt(ADDED));
    assertEquals(0, response.jsonPath().getInt(SKIPPED));
    assertEquals(
        List.of(
            "MT:100:A>G|homozygous|5|PASS",
            "MT:200:A>G|homozygous|5|PASS",
            "MT:300:A>G|homozygous|5|PASS",
            "MT:400:A>G|homozygous|5|PASS"),
        observed("Mito"));
  }

  @Test
  void refSeqNamesLoadTheSameRowsAsChrNames() {
    fixture("RefSeqNames", 1);
    fixture("ChrNames", 1);
    String refSeq =
        vcf(
            "RefSeqNames",
            record("NC_000019.10", 100, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("refseq:NC_000023.11", 200, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("NC_012920.1", 300, "A", "G", "PASS", GT_DP, "1/1:5"),
            record("NC_000001.11", 400, "A", "G", "PASS", GT_DP, "0/1:5"));
    String chr =
        vcf(
            "ChrNames",
            record("chr19", 100, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("chrX", 200, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("chrM", 300, "A", "G", "PASS", GT_DP, "1/1:5"),
            record("1", 400, "A", "G", "PASS", GT_DP, "0/1:5"));

    assertEquals(200, post(refSeq).getStatusCode());
    assertEquals(200, post(chr).getStatusCode());

    assertEquals(4, observed("RefSeqNames").size());
    assertEquals(observed("ChrNames"), observed("RefSeqNames"));
  }

  @Test
  void refSeqIdsSayTheBuildInTheHeaderOrInARecord_andAnotherVersionIsRefusedAnywhere() {
    String body = record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5");
    String refSeq38 = record("NC_000019.10", 100, "A", "G", "PASS", GT_DP, "0/1:5");
    String refSeq37 = record("NC_000019.9", 100, "A", "G", "PASS", GT_DP, "0/1:5");
    String mito = record("NC_012920.1", 100, "A", "G", "PASS", GT_DP, "0/1:5");
    List<List<String>> cases =
        List.of(
            List.of("##contig=<ID=NC_000019.10>\n", body, ""),
            List.of("", refSeq38, ""),
            List.of("##contig=<ID=refseq:NC_000019.10>\n", body, ""),
            List.of("##contig=<ID=NC_000019.9>\n", body, "NC_000019.9"),
            List.of(GRCH38, refSeq37, "NC_000019.9"),
            List.of(GRCH38 + "##contig=<ID=NC_000019.9>\n", refSeq38, "NC_000019.9"),
            List.of("", mito, "does not say"),
            List.of("##contig=<ID=NC_012920.1>\n", body, "does not say"));
    for (int i = 0; i < cases.size(); i++) {
      String key = "RefBuild" + i;
      fixture(key, 1);
      List<String> test = cases.get(i);
      String text = HEADER + test.get(0) + COLUMNS + "\t" + key + "\n" + test.get(1) + "\n";

      Response response = post(text);

      if (test.get(2).isEmpty()) {
        assertEquals(200, response.getStatusCode(), "case " + i + ": " + response.asString());
        assertEquals(1, observed(key).size(), "case " + i);
      } else {
        assertEquals(400, response.getStatusCode(), "case " + i);
        assertTrue(response.asString().contains(test.get(2)), "case " + i + response.asString());
        assertEquals(List.of(), observed(key), "case " + i);
      }
    }
  }

  @Test
  void zygosityIsStoredByGenotype_andHalfMissingHasNone() {
    fixture("Zyg", 1);
    String text =
        vcf(
            "Zyg",
            record("19", 100, "A", "G", "PASS", "GT", "0/1"),
            record("19", 200, "A", "G", "PASS", "GT", "1|1"),
            record("19", 300, "A", "G", "PASS", "GT", "./1"),
            record("19", 400, "A", "G", "PASS", "GT", "1"),
            record("19", 500, "A", "G", "PASS", "GT", "0/0"),
            record("19", 600, "A", "G", "PASS", "GT", "./."));

    Response response = post(text);

    assertEquals(4, response.jsonPath().getInt(ADDED));
    assertEquals(
        List.of(
            "19:100:A>G|heterozygous|null|PASS",
            "19:200:A>G|homozygous|null|PASS",
            "19:300:A>G|null|null|PASS",
            "19:400:A>G|hemizygous|null|PASS"),
        observed("Zyg"));
  }

  @Test
  void filterResultIsPassOrTheFailedFiltersOfRecordAndSample_andEmptyWhenNoneWasApplied() {
    fixture("Flt", 1);
    String text =
        vcf(
            "Flt",
            record("19", 100, "A", "G", "PASS", GT_FT, "0/1:."),
            record("19", 200, "A", "G", "LowQual;LowDepth", GT_FT, "0/1:."),
            record("19", 300, "A", "G", ".", GT_FT, "0/1:."),
            record("19", 400, "A", "G", "PASS", GT_FT, "0/1:LowDP"),
            record("19", 500, "A", "G", "LowQual", GT_FT, "0/1:LowDP"));

    post(text);

    assertEquals(
        List.of(
            "19:100:A>G|heterozygous|null|PASS",
            "19:200:A>G|heterozygous|null|LowDepth;LowQual",
            "19:300:A>G|heterozygous|null|null",
            "19:400:A>G|heterozygous|null|LowDP",
            "19:500:A>G|heterozygous|null|LowDP;LowQual"),
        observed("Flt"));
  }

  @Test
  void sameVariantTwiceForOneSampleIsRefusedAndNamed() {
    fixture("Dup", 1);
    String text =
        vcf(
            "Dup",
            record("19", 10000, "CA", "CTA", "PASS", GT_DP, "0/1:8"),
            record("19", 10000, "C", "CT", "PASS", GT_DP, "0/1:8"));

    Response response = post(text);

    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains("Dup"), response.asString());
    assertTrue(response.asString().contains("19:10000"), response.asString());
    assertEquals(List.of(), observed("Dup"));
  }

  @Test
  void buildMustBeGrch38_fromTheHeaderItsLengthsOrTheParameter_andAnotherBuildIsAlwaysRefused() {
    String chr19 = "##contig=<ID=chr19,length=%d>\n";
    List<BuildCase> cases =
        List.of(
            new BuildCase("##reference=file:///ref/GRCh38_full.fa\n", Map.of(), null),
            new BuildCase("##assembly=hg38\n", Map.of(), null),
            new BuildCase("##contig=<ID=chr19,assembly=GRCh38>\n", Map.of(), null),
            new BuildCase("##reference=GCF_000001405.40\n", Map.of(), null),
            new BuildCase(chr19.formatted(58617616), Map.of(), null),
            new BuildCase("", Map.of("assembly", "GRCh38"), null),
            new BuildCase("", Map.of(), "assembly=GRCh38"),
            new BuildCase("##contig=<ID=chr19,length=abc>\n", Map.of("assembly", "GRCh38"), null),
            new BuildCase(
                "##contig=<ID=chr19,length=58617616,assembly=GRCh38,md5=85f9f4fc152c58cb37913c06110a3ddf>\n",
                Map.of(),
                null),
            new BuildCase(
                "##reference=file:///refs/gencode_v37/GRCh38.primary_assembly.genome.fa\n",
                Map.of(),
                null),
            new BuildCase(
                "##reference=file:///refs/gencode_v37/GRCh38.primary_assembly.genome.fa\n",
                Map.of("assembly", "GRCh38"),
                null),
            new BuildCase("##reference=file:///data/lab37/hg38.fa\n", Map.of(), null),
            new BuildCase(
                "##reference=file:///refs/hg19/genome.fa\n", Map.of("assembly", "GRCh38"), "hg19"),
            new BuildCase(
                "##reference=file:///refs/chm13v2.0.fa\n", Map.of("assembly", "GRCh38"), "chm13"),
            new BuildCase("##reference=hg19\n", Map.of("assembly", "GRCh38"), "hg19"),
            new BuildCase(chr19.formatted(59128983), Map.of("assembly", "GRCh38"), "GRCh37"),
            new BuildCase(GRCH38, Map.of("assembly", "GRCh37"), "GRCh37"));
    for (int i = 0; i < cases.size(); i++) {
      String key = "Build" + i;
      fixture(key, 1);
      BuildCase buildCase = cases.get(i);
      String text =
          HEADER
              + buildCase.headerLine()
              + COLUMNS
              + "\t"
              + key
              + "\n"
              + record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")
              + "\n";

      Response response = post(text, buildCase.params());

      if (buildCase.refusalMentions() == null) {
        assertEquals(200, response.getStatusCode(), "case " + i + ": " + response.asString());
        assertEquals(1, observed(key).size(), "case " + i);
      } else {
        assertEquals(400, response.getStatusCode(), "case " + i);
        assertTrue(
            response.asString().contains(buildCase.refusalMentions()),
            "case " + i + ": " + response.asString());
        assertEquals(List.of(), observed(key), "case " + i);
      }
    }
  }

  @Test
  void experimentThatNamesAnotherBuildIsRefused() {
    fixture("BuildExp", 1);
    database
        .getSchema(SCHEMA_NAME)
        .getTable(EXPERIMENTS)
        .update(row("BuildExp_E1").setString("reference genome used", "GRCh37"));

    Response response = post(vcf("BuildExp", record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")));

    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains("GRCh37"), response.asString());
    assertEquals(List.of(), observed("BuildExp"));
  }

  @Test
  void plainGzippedAndBgzippedFilesLoadTheSame() throws IOException {
    fixture("FmtPlain", 1);
    fixture("FmtGz", 1);
    fixture("FmtBgz", 1);
    String record = record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5");

    Response plain = post(vcf("FmtPlain", record));
    Response gz = post(gzip(vcf("FmtGz", record)));
    Response bgz = post(bgzip(vcf("FmtBgz", record)));

    for (Response response : List.of(plain, gz, bgz)) {
      assertEquals(200, response.getStatusCode(), response.asString());
      assertEquals(1, response.jsonPath().getInt(ADDED));
    }
    assertEquals(List.of("19:100:A>G|heterozygous|5|PASS"), observed("FmtBgz"));
  }

  @Test
  void compressedFileWithoutFinalNewlineLoadsItsLastLine_andLowercaseBasesAreStoredUpperCase()
      throws IOException {
    fixture("NoNlGz", 1);
    fixture("NoNlBgz", 1);
    fixture("Lower", 1);
    String record = record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5");

    Response gz = post(gzip(stripFinalNewline(vcf("NoNlGz", record))));
    Response bgz = post(bgzip(stripFinalNewline(vcf("NoNlBgz", record))));
    Response lower = post(vcf("Lower", record("19", 100, "a", "g", "PASS", GT_DP, "0/1:5")));

    assertEquals(200, gz.getStatusCode(), gz.asString());
    assertEquals(200, bgz.getStatusCode(), bgz.asString());
    assertEquals(List.of("19:100:A>G|heterozygous|5|PASS"), observed("NoNlGz"));
    assertEquals(List.of("19:100:A>G|heterozygous|5|PASS"), observed("NoNlBgz"));
    assertEquals(200, lower.getStatusCode(), lower.asString());
    assertEquals(List.of("19:100:A>G|heterozygous|5|PASS"), observed("Lower"));
  }

  @Test
  void userWithInsertAndUpdateButNoReadRightOnSamplesGetsAClearRefusal() {
    fixture("NoSamples", 1);
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.createRole("VcfNoSamplesRole");
    schema.grant(
        "VcfNoSamplesRole", new TablePermission(OBSERVED).select(true).insert(true).update(true));
    schema.grant("VcfNoSamplesRole", new TablePermission(VARIANTS).select(true).insert(true));
    database.setUserPassword(NO_SAMPLES, NO_SAMPLES.value());
    schema.addMember(NO_SAMPLES, "VcfNoSamplesRole");
    login(NO_SAMPLES, NO_SAMPLES.value());

    Response response = post(vcf("NoSamples", record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")));

    assertEquals(400, response.getStatusCode(), response.asString());
    assertTrue(
        response.asString().contains("requires VIEWER permission for table: Samples"),
        response.asString());
    assertEquals(List.of(), observed("NoSamples"));
  }

  @Test
  void invalidLineOrHeaderInALargePlainFileIsNamed_notCalledCutOff() {
    fixture("BigBad", 1);
    String big = bulk("BigBad", 3000);
    int headerLines = (HEADER + GRCH38 + COLUMNS + "\tBigBad\n").split("\n").length;
    String badRecord = big.replace("19\t2500\t.\tA\tC", "19\tnotanumber\t.\tA\tC");
    String badHeader = big.replace("##fileformat=VCFv4.2", "##fileformat=VCFv4.5");

    Response record = post(badRecord);
    Response header = post(badHeader);

    assertEquals(400, record.getStatusCode());
    String message = record.jsonPath().getString("errors[0].message");
    assertTrue(message.contains("Line " + (headerLines + 1501) + " "), message);
    assertTrue(!message.contains("cut off"), message);
    assertEquals(1, message.split("Line ", -1).length - 1, message);
    assertEquals(400, header.getStatusCode());
    assertTrue(!header.asString().contains("cut off"), header.asString());
    assertTrue(header.asString().contains("header"), header.asString());
    assertEquals(List.of(), observed("BigBad"));
  }

  @Test
  void sameVariantOnTwoChromosomesAndAnExistingRowOnAnotherBuildAreRowsOfTheirOwn() {
    fixture("Key", 1);
    database
        .getSchema(SCHEMA_NAME)
        .getTable(VARIANTS)
        .insert(
            row("GRCh37:21:100:A:G")
                .setString("genomic assembly id", "GRCh37")
                .setString("chromosome", "21")
                .setLong("start position", 100L)
                .setString("reference allele", "A")
                .setString("alternate allele", "G"));
    database
        .getSchema(SCHEMA_NAME)
        .getTable(OBSERVED)
        .insert(
            new Row()
                .setString(VARIANT, "GRCh37:21:100:A:G")
                .setString("individual", "Key")
                .setString("sample", "Key")
                .setString("zygosity", "homozygous"));
    String text =
        vcf(
            "Key",
            record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("20", 100, "A", "G", "PASS", GT_DP, "0/1:5"),
            record("21", 100, "A", "G", "PASS", GT_DP, "0/1:5"));

    Response first = post(text);
    Response second = post(text);

    assertEquals(3, first.jsonPath().getInt(ADDED));
    assertEquals(0, second.jsonPath().getInt(ADDED));
    assertEquals(3, second.jsonPath().getInt(UPDATED));
    List<Row> stored = rows("Key");
    assertEquals(4, stored.size());
    assertEquals(
        Set.of("19GRCh38", "20GRCh38", "21GRCh38", "21GRCh37"),
        stored.stream()
            .map(row -> variantRow(row.getString(VARIANT)))
            .map(row -> row.getString("chromosome") + row.getString("genomic assembly id"))
            .collect(Collectors.toSet()));
    Row csvRow =
        stored.stream()
            .filter(row -> "GRCh37:21:100:A:G".equals(row.getString(VARIANT)))
            .findFirst()
            .orElseThrow();
    assertEquals("homozygous", csvRow.getString("zygosity"));
  }

  @Test
  void secondHeaderAndBlankLineInTheMiddleAreNamed_andABlankLastLineIsIgnored() {
    fixture("Blank", 1);
    fixture("Blank2", 1);
    fixture("Blank3", 1);
    String record = record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5");

    Response trailing = post(vcf("Blank", record) + "\n");
    Response secondHeader = post(vcf("Blank2", record) + vcf("Blank2", record));
    Response blankMiddle =
        post(
            vcf("Blank3", record)
                .replace(record + "\n", record + "\n\n" + record.replace("100", "200") + "\n"));

    assertEquals(200, trailing.getStatusCode(), trailing.asString());
    assertEquals(1, trailing.jsonPath().getInt(ADDED));
    assertEquals(400, secondHeader.getStatusCode());
    assertTrue(secondHeader.asString().contains("second header"), secondHeader.asString());
    assertEquals(400, blankMiddle.getStatusCode());
    assertTrue(blankMiddle.asString().contains("is blank"), blankMiddle.asString());
  }

  @Test
  void blankParametersCountAsNotGiven() {
    fixture("BlankParam", 1);

    Response response =
        post(
            vcf("BlankParam", record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")),
            Map.of("experiment", "", "assembly", ""));

    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals(1, response.jsonPath().getInt(ADDED));
  }

  @Test
  void longListOfFailedFiltersLoads() {
    fixture("LongFilter", 1);
    String filters =
        java.util.stream.IntStream.range(0, 60)
            .mapToObj("Filter%03d"::formatted)
            .collect(Collectors.joining(";"));

    Response response =
        post(vcf("LongFilter", record("19", 100, "A", "G", filters, GT_DP, "0/1:5")));

    assertEquals(200, response.getStatusCode(), response.asString());
    assertEquals("19:100:A>G|heterozygous|5|" + filters, observed("LongFilter").get(0));
  }

  @Test
  void fileThatWasCutOffIsRefusedAndNothingIsStored() throws IOException {
    fixture("CutGz", 1);
    fixture("CutBgz", 1);
    fixture("CutPlain", 1);
    byte[] gz = gzip(bulk("CutGz", 3000));
    byte[] bgz = bgzip(bulk("CutBgz", 3000));
    byte[] plain = bulk("CutPlain", 3000).getBytes(StandardCharsets.UTF_8);

    Response cutGz = post(Arrays.copyOf(gz, gz.length * 6 / 10));
    Response cutGzEnd = post(Arrays.copyOf(gz, gz.length - 4));
    Response cutBgz = post(Arrays.copyOf(bgz, bgz.length - 28));
    Response cutPlain = post(Arrays.copyOf(plain, plain.length - 7));

    for (Response response : List.of(cutGz, cutGzEnd, cutBgz, cutPlain)) {
      assertEquals(400, response.getStatusCode(), response.asString());
      assertTrue(response.asString().contains("cut off"), response.asString());
    }
    assertEquals(List.of(), observed("CutGz"));
    assertEquals(List.of(), observed("CutBgz"));
    assertEquals(List.of(), observed("CutPlain"));
  }

  @Test
  void errorLateInALargeFileLeavesNothingStored_andALargeFileLoadsInBatches() {
    fixture("Late", 1);
    fixture("Large", 1);
    String late = bulk("Late", 2500) + record("19", 1000 + 7, "A", "C", "PASS", GT_DP, "0/1:5");

    Response refused = post(late);
    Response large = post(bulk("Large", 2500));

    assertEquals(400, refused.getStatusCode());
    assertEquals(List.of(), observed("Late"));
    assertEquals(200, large.getStatusCode());
    assertEquals(2500, large.jsonPath().getInt(ADDED));
    assertEquals(2500, rows("Large").size());
  }

  @Test
  void userWithoutInsertAndUpdateIsRefusedBeforeTheBodyIsRead_andAnEditorLoads() {
    fixture("Rights", 1);
    String record = record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5");
    login(VIEWER, VIEWER.value());
    Response viewer = post("this is not a vcf file".getBytes(StandardCharsets.UTF_8));
    login(EDITOR, EDITOR.value());
    Response editor = post(vcf("Rights", record));

    assertEquals(400, viewer.getStatusCode());
    assertTrue(viewer.asString().contains("insert and update"), viewer.asString());
    assertEquals(200, editor.getStatusCode(), editor.asString());
    assertEquals(1, observed("Rights").size());
  }

  @Test
  void asyncLoadAnswersAtOnceWithATaskThatEndsWithTheMessageAndTheCounts() {
    fixture("Async", 1);
    String record = record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5");

    Response submitted = post(vcf("Async", record), Map.of("async", "true"));

    assertEquals(200, submitted.getStatusCode(), submitted.asString());
    String id = submitted.jsonPath().getString("id");
    assertTrue(submitted.jsonPath().getString("url").endsWith("/api/tasks/" + id));
    Response finished = waitForTask(submitted.jsonPath().getString("url"));
    assertEquals("COMPLETED", finished.jsonPath().getString("status"));
    assertTrue(
        finished.jsonPath().getString("description").startsWith("Added 1, updated 0 and skipped 0"),
        finished.asString());
    assertEquals(1, observed("Async").size());
  }

  @Test
  void asyncLoadThatIsRefusedEndsTheTaskInErrorWithTheReasonAndLoadsNothing() {
    fixture("AsyncBad", 1);
    String noBuild =
        HEADER
            + COLUMNS
            + "\tAsyncBad\n"
            + record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")
            + "\n";

    Response submitted = post(noBuild, Map.of("async", "true"));

    assertEquals(200, submitted.getStatusCode(), submitted.asString());
    Response finished = waitForTask(submitted.jsonPath().getString("url"));
    assertEquals("ERROR", finished.jsonPath().getString("status"));
    assertTrue(
        finished.jsonPath().getString("description").contains("does not say which genome build"),
        finished.asString());
    assertEquals(List.of(), observed("AsyncBad"));
  }

  @Test
  void asyncLoadChecksTheRightsBeforeTheBodyIsReadAndSubmitsNoTask() {
    login(VIEWER, VIEWER.value());

    Response viewer = post("not a vcf".getBytes(StandardCharsets.UTF_8), Map.of("async", "true"));

    assertEquals(400, viewer.getStatusCode());
    assertTrue(viewer.asString().contains("insert and update"), viewer.asString());
    assertTrue(!viewer.asString().contains("\"url\""), viewer.asString());
  }

  private static Response waitForTask(String url) {
    Response poll = given().sessionId(sessionId).when().get(url);
    for (int i = 0; i < 120; i++) {
      String status = poll.jsonPath().getString("status");
      if (status != null && !"RUNNING".equals(status) && !"WAITING".equals(status)) {
        return poll;
      }
      try {
        Thread.sleep(500);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(e);
      }
      poll = given().sessionId(sessionId).when().get(url);
    }
    throw new IllegalStateException("Task did not finish: " + poll.asString());
  }

  @Test
  void registryWithoutObservedVariantsGivesAClearError() {
    Response response =
        given()
            .sessionId(sessionId)
            .body(vcf("Any", record("19", 100, "A", "G", "PASS", GT_DP, "0/1:5")))
            .when()
            .post("/" + SCHEMA_WITHOUT_BETA + "/api/vcf");

    assertEquals(400, response.getStatusCode());
    assertTrue(response.asString().contains(OBSERVED), response.asString());
    assertTrue(response.asString().contains("PATIENT_REGISTRY_BETA"), response.asString());
  }

  private record BuildCase(String headerLine, Map<String, String> params, String refusalMentions) {}

  private static Row row(String id) {
    return new Row().setString(ID, id);
  }

  private static String twoSamples(String first, String second, long position) {
    return HEADER
        + GRCH38
        + COLUMNS
        + "\t"
        + first
        + "\t"
        + second
        + "\n"
        + record("19", position, "A", "G", "PASS", GT_DP, "0/1:5", "0/1:5")
        + "\n";
  }

  private static void fixtureWithIds(String key, String... localIds) {
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.getTable(INDIVIDUALS).insert(row(key));
    schema
        .getTable(SAMPLES)
        .insert(row(key).setString("individuals", key).setStringArray("local sample id", localIds));
    schema.getTable(EXPERIMENTS).insert(row(key + "_E1").setString("sample", key));
  }

  private static List<String> experimentsOf(String sample) {
    return rows(sample).stream()
        .flatMap(row -> Arrays.stream(row.getStringArray(EXPERIMENTS_COLUMN)))
        .sorted()
        .toList();
  }

  private static void fixture(String key, int experiments) {
    Schema schema = database.getSchema(SCHEMA_NAME);
    schema.getTable(INDIVIDUALS).insert(row(key));
    schema.getTable(SAMPLES).insert(row(key).setString("individuals", key));
    for (int i = 1; i <= experiments; i++) {
      schema.getTable(EXPERIMENTS).insert(row(key + "_E" + i).setString("sample", key));
    }
  }

  private static String record(
      String chromosome,
      long position,
      String ref,
      String alt,
      String filter,
      String format,
      String... sampleColumns) {
    List<String> columns =
        new ArrayList<>(
            List.of(
                chromosome, String.valueOf(position), ".", ref, alt, "50", filter, ".", format));
    columns.addAll(Arrays.asList(sampleColumns));
    return String.join("\t", columns);
  }

  private static String stripFinalNewline(String text) {
    return text.substring(0, text.length() - 1);
  }

  private static String vcf(String sample, String... records) {
    return HEADER + GRCH38 + COLUMNS + "\t" + sample + "\n" + String.join("\n", records) + "\n";
  }

  private static String bulk(String sample, int count) {
    StringBuilder text = new StringBuilder(HEADER + GRCH38 + COLUMNS + "\t" + sample + "\n");
    for (int i = 0; i < count; i++) {
      text.append(record("19", 1000L + i, "A", "C", "PASS", GT_DP, "0/1:20")).append("\n");
    }
    return text.toString();
  }

  private static String randomBases(Random random, int length) {
    StringBuilder bases = new StringBuilder();
    for (int i = 0; i < length; i++) {
      bases.append("ACGT".charAt(random.nextInt(4)));
    }
    return bases.toString();
  }

  private static Response post(String text) {
    return post(text.getBytes(StandardCharsets.UTF_8), Map.of());
  }

  private static Response post(String text, Map<String, String> params) {
    return post(text.getBytes(StandardCharsets.UTF_8), params);
  }

  private static Response post(byte[] body) {
    return post(body, Map.of());
  }

  private static Response post(byte[] body, Map<String, String> params) {
    RequestSpecification request = given().sessionId(sessionId).body(body);
    params.forEach(request::queryParam);
    return request.when().post(VCF_PATH);
  }

  private static byte[] gzip(String text) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
      gzip.write(text.getBytes(StandardCharsets.UTF_8));
    }
    return bytes.toByteArray();
  }

  private static byte[] bgzip(String text) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (BlockCompressedOutputStream out = new BlockCompressedOutputStream(bytes, (Path) null)) {
      out.write(text.getBytes(StandardCharsets.UTF_8));
    }
    return bytes.toByteArray();
  }

  private static List<Row> rows(String sample) {
    return database
        .getSchema(SCHEMA_NAME)
        .getTable(OBSERVED)
        .where(f("sample", f(ID, EQUALS, sample)))
        .retrieveRows();
  }

  private static List<String> observed(String sample) {
    return rows(sample).stream()
        .map(
            row -> {
              Row variant = variantRow(row.getString(VARIANT));
              return String.join(
                  "|",
                  variant.getString("chromosome")
                      + ":"
                      + variant.getLong("start position")
                      + ":"
                      + variant.getString("reference allele")
                      + ">"
                      + variant.getString("alternate allele"),
                  String.valueOf(row.getString("zygosity")),
                  String.valueOf(row.getInteger("read depth")),
                  String.valueOf(row.getString("filter")));
            })
        .sorted()
        .toList();
  }

  private static Row variantRow(String id) {
    return database
        .getSchema(SCHEMA_NAME)
        .getTable(VARIANTS)
        .where(f(ID, EQUALS, id))
        .retrieveRows()
        .get(0);
  }
}
