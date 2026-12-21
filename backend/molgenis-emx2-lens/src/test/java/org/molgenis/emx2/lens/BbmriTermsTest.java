package org.molgenis.emx2.lens;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.datamodels.profiles.SchemaFromProfile;
import org.molgenis.emx2.io.tablestore.TableStoreForCsvFilesClasspath;

class BbmriTermsTest {

  record Section(String table, String column, Map<String, String> terms) {}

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

  private final SchemaMetadata model =
      new SchemaFromProfile("_profiles/PatientRegistryBeta.yaml").create();
  private final TableStoreForCsvFilesClasspath ontologies =
      new TableStoreForCsvFilesClasspath("/_ontologies");

  @Test
  void noTermIsListedTwiceUnderALensKey() {
    assertDoesNotThrow(BbmriTermsTest::readSections);
  }

  @Test
  void everyLensKeyIsThereAndColumnsAreOntologyColumnsOfTheModel() {
    Set<String> wrong = new HashSet<>();
    Map<String, Section> sections = readSections();
    assertEquals(BBMRI_VALUES.keySet(), sections.keySet());
    sections.forEach(
        (key, section) -> {
          if (ontologyOf(section) == null) {
            wrong.add(key + ": " + section.table() + "." + section.column());
          }
        });
    assertEquals(Set.of(), wrong);
  }

  @Test
  void everyTermOfTheColumnsOntologyIsMapped() {
    Set<String> missing = new HashSet<>();
    readSections()
        .forEach(
            (key, section) -> {
              for (String term : termsOfOntology(ontologyOf(section))) {
                if (!section.terms().containsKey(term)) {
                  missing.add(key + ": " + term);
                }
              }
            });
    assertEquals(Set.of(), missing);
  }

  @Test
  void everyMappedTermExistsInTheColumnsOntology() {
    Set<String> unknown = new HashSet<>();
    readSections()
        .forEach(
            (key, section) -> {
              Set<String> existing = termsOfOntology(ontologyOf(section));
              for (String term : section.terms().keySet()) {
                if (!existing.contains(term)) {
                  unknown.add(key + ": " + term);
                }
              }
            });
    assertEquals(Set.of(), unknown);
  }

  @Test
  void everyValueIsABbmriValueOfItsLensKeyOrEmpty() {
    Set<String> wrong = new HashSet<>();
    readSections()
        .forEach(
            (key, section) ->
                section
                    .terms()
                    .forEach(
                        (term, value) -> {
                          if (value != null && !BBMRI_VALUES.get(key).contains(value)) {
                            wrong.add(key + ": " + term + " = " + value);
                          }
                        }));
    assertEquals(Set.of(), wrong);
  }

  private String ontologyOf(Section section) {
    TableMetadata table = model.getTableMetadata(section.table());
    Column column = table == null ? null : table.getColumn(section.column());
    if (column == null || column.getColumnType() != ColumnType.ONTOLOGY) {
      return null;
    }
    return column.getRefTableName();
  }

  private Set<String> termsOfOntology(String ontology) {
    Set<String> terms = new HashSet<>();
    ontologies.readTable(ontology).forEach(term -> terms.add(term.getString("name")));
    return terms;
  }

  private static Map<String, Section> readSections() {
    try (InputStream in = BbmriTermsTest.class.getResourceAsStream("/lens/bbmri-terms.yaml")) {
      return YAMLMapper.builder()
          .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
          .build()
          .readValue(in, new TypeReference<>() {});
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
