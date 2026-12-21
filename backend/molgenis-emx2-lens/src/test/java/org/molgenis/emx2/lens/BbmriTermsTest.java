package org.molgenis.emx2.lens;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesClasspath;

class BbmriTermsTest {

  private static final Map<String, String> ONTOLOGY_OF_KEY =
      Map.of(
          "gender", "Gender at birth",
          "sample_kind", "Sample type",
          "storage_temperature", "Storage conditions");

  private static final Map<String, Set<String>> BBMRI_VALUES =
      Map.of(
          "gender", Set.of("male", "female", "other"),
          "sample_kind",
              Set.of(
                  "blood-serum",
                  "tissue-frozen",
                  "whole-blood",
                  "blood-plasma",
                  "derivative-other",
                  "tissue-other",
                  "peripheral-blood-cells-vital",
                  "urine",
                  "rna",
                  "liquid-other",
                  "buffy-coat",
                  "dna",
                  "csf-liquor",
                  "stool-faeces",
                  "bone-marrow",
                  "tissue-ffpe",
                  "saliva",
                  "ascites",
                  "swab",
                  "dried-whole-blood"),
          "storage_temperature",
              Set.of(
                  "temperatureRoom",
                  "temperature2to10",
                  "four_degrees",
                  "temperature-18to-35",
                  "temperature-60to-85",
                  "temperatureGN",
                  "temperatureLN",
                  "temperatureOther"));

  private final List<Row> rows = readTerms();

  @Test
  void everyOntologyTermHasARow() {
    TableStoreForCsvFilesClasspath ontologies = new TableStoreForCsvFilesClasspath("/_ontologies");
    Set<String> missing = new HashSet<>();
    ONTOLOGY_OF_KEY.forEach(
        (key, ontology) -> {
          Set<String> mapped = termsOf(key);
          for (Row term : ontologies.readTable(ontology)) {
            if (!mapped.contains(term.getString("name"))) {
              missing.add(key + ": " + term.getString("name"));
            }
          }
        });
    assertEquals(Set.of(), missing);
  }

  @Test
  void everyRowNamesAnExistingTerm() {
    TableStoreForCsvFilesClasspath ontologies = new TableStoreForCsvFilesClasspath("/_ontologies");
    Set<String> unknown = new HashSet<>();
    ONTOLOGY_OF_KEY.forEach(
        (key, ontology) -> {
          Set<String> existing = new HashSet<>();
          ontologies.readTable(ontology).forEach(term -> existing.add(term.getString("name")));
          termsOf(key).stream()
              .filter(term -> !existing.contains(term))
              .forEach(term -> unknown.add(key + ": " + term));
        });
    assertEquals(Set.of(), unknown);
  }

  @Test
  void everyValueIsABbmriValueOfItsKeyOrEmpty() {
    Set<String> wrong = new HashSet<>();
    for (Row row : rows) {
      String value = row.getString("value");
      Set<String> allowed = BBMRI_VALUES.get(row.getString("key"));
      if (allowed == null || (value != null && !allowed.contains(value))) {
        wrong.add(row.getString("key") + ": " + row.getString("term") + " = " + value);
      }
    }
    assertEquals(Set.of(), wrong);
  }

  @Test
  void noTermAppearsTwiceForAKey() {
    Set<String> seen = new HashSet<>();
    Set<String> twice = new HashSet<>();
    for (Row row : rows) {
      String pair = row.getString("key") + ": " + row.getString("term");
      if (!seen.add(pair)) {
        twice.add(pair);
      }
    }
    assertEquals(Set.of(), twice);
  }

  private Set<String> termsOf(String key) {
    Set<String> terms = new HashSet<>();
    rows.stream()
        .filter(row -> key.equals(row.getString("key")))
        .forEach(row -> terms.add(row.getString("term")));
    return terms;
  }

  private static List<Row> readTerms() {
    try (Reader reader =
        new InputStreamReader(
            BbmriTermsTest.class.getResourceAsStream("/lens/bbmri-terms.csv"),
            StandardCharsets.UTF_8)) {
      List<Row> list = new ArrayList<>();
      CsvTableReader.read(reader).forEach(list::add);
      return list;
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
