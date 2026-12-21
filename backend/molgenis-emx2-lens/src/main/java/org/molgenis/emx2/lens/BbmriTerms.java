package org.molgenis.emx2.lens;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.molgenis.emx2.MolgenisException;

/** The map from EMX2 ontology terms to BBMRI values, read from {@code lens/bbmri-terms.yaml}. */
final class BbmriTerms {

  /** The EMX2 column that a Lens key reads, and the BBMRI value of each term of its ontology. */
  record Group(String table, String column, Map<String, String> terms) {

    /** The terms that map to the BBMRI value. */
    List<String> termsOf(String value) {
      return terms.entrySet().stream()
          .filter(entry -> value.equals(entry.getValue()))
          .map(Map.Entry::getKey)
          .toList();
    }

    /** The terms that have no BBMRI value. */
    List<String> unmapped() {
      List<String> names = new ArrayList<>();
      terms.forEach(
          (name, value) -> {
            if (value == null) {
              names.add(name);
            }
          });
      return names;
    }
  }

  private static final String RESOURCE = "/lens/bbmri-terms.yaml";
  private static final Map<String, Group> GROUPS = read();

  private BbmriTerms() {
    // no instances
  }

  static Group group(String lensKey) {
    return GROUPS.get(lensKey);
  }

  private static Map<String, Group> read() {
    try (InputStream stream = BbmriTerms.class.getResourceAsStream(RESOURCE)) {
      if (stream == null) {
        throw new MolgenisException("Resource " + RESOURCE + " is missing");
      }
      return new YAMLMapper().readValue(stream, new TypeReference<Map<String, Group>>() {});
    } catch (IOException e) {
      throw new MolgenisException("Cannot read " + RESOURCE + ": " + e.getMessage(), e);
    }
  }
}
