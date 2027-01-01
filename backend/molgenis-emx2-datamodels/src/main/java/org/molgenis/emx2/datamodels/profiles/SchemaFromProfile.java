package org.molgenis.emx2.datamodels.profiles;

import static org.molgenis.emx2.datamodels.profiles.PostProcessProfiles.csvStringToList;
import static org.molgenis.emx2.io.emx2.Emx2.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.*;
import java.net.URISyntaxException;
import java.util.*;
import java.util.stream.Collectors;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.SchemaMetadata;
import org.molgenis.emx2.io.ImportDataModelTask;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.io.readers.CsvTableReader;

public class SchemaFromProfile {

  public static final String SHARED_MODELS_DIR = "/_models/shared";
  public static final String SPECIFIC_MODELS_DIR = "/_models/specific";

  private final Profiles profiles;

  /** Constructor without specific YAML file when you want everything */
  public SchemaFromProfile() {
    this.profiles = new Profiles();
  }

  /** Constructor with a specific profile YAML file */
  public SchemaFromProfile(String yamlFileLocation) {
    if (!yamlFileLocation.endsWith(".yaml")) {
      throw new MolgenisException("Input YAML file name must end in '.yaml'");
    }
    InputStream yamlStream =
        Objects.requireNonNull(
            ImportDataModelTask.class.getClassLoader().getResourceAsStream(yamlFileLocation));
    try (InputStreamReader yaml = new InputStreamReader(yamlStream)) {
      this.profiles = new ObjectMapper(new YAMLFactory()).readValue(yaml, Profiles.class);
    } catch (Exception e) {
      throw new MolgenisException(e.getMessage(), e);
    }
  }

  public Profiles getProfiles() {
    return profiles;
  }

  public SchemaMetadata create() throws MolgenisException {
    return create(true);
  }

  public Map<String, List<Row>> createRowsPerTable() throws MolgenisException {
    return createRowsPerTable(true);
  }

  public Map<String, List<Row>> createRowsPerTable(boolean filterByProfiles)
      throws MolgenisException {
    List<Row> createRows = createRows(filterByProfiles);
    Map<String, List<Row>> rowsPerTable = new HashMap<>();
    for (Row row : createRows) {
      String tableName = row.getString("tableName");
      if (!rowsPerTable.containsKey(tableName)) {
        rowsPerTable.put(tableName, new ArrayList<>());
      }
      rowsPerTable.get(tableName).add(row);
    }
    return rowsPerTable;
  }

  public SchemaMetadata create(boolean filterByProfiles) throws MolgenisException {
    return Emx2.fromRowList(createRows(filterByProfiles));
  }

  public List<Row> createRows(boolean filterByProfiles) throws MolgenisException {
    List<Row> modelRows = new ArrayList<>();
    try {
      modelRows.addAll(getRowsFromAllModels(SHARED_MODELS_DIR));
      modelRows.addAll(getRowsFromAllModels(SPECIFIC_MODELS_DIR));
    } catch (Exception e) {
      throw new MolgenisException(e.getMessage());
    }
    return selectRows(modelRows, this.profiles.getProfileTagsList());
  }

  /** From a classpath dir, get the rows of all EMX2 model files */
  public static List<Row> getRowsFromAllModels(String directory)
      throws URISyntaxException, IOException {
    List<Row> rows = new ArrayList<>();
    String[] modelsList = new ResourceListing().retrieve(directory);
    for (String schemaLoc :
        Arrays.stream(modelsList).filter(model -> !model.endsWith(".md")).toList()) {
      CsvTableReader.read(
              new InputStreamReader(
                  Objects.requireNonNull(
                      SchemaFromProfile.class.getResourceAsStream(directory + "/" + schemaLoc))))
          .forEach(rows::add);
    }
    return rows;
  }

  /** Keep the rows that have one of the selected profiles; all rows if no profile is selected */
  static List<Row> selectRows(List<Row> modelRows, List<String> profilesSelected) {
    if (profilesSelected.isEmpty()) {
      return modelRows;
    }
    List<Row> keepRows = new ArrayList<>();
    for (Row row : modelRows) {
      List<String> profiles = csvStringToList(row.getString("profiles"));
      if (profiles.isEmpty()) {
        throw new MolgenisException("No profiles for " + row);
      }
      if (!Collections.disjoint(profiles, profilesSelected)) {
        keepRows.add(row);
      }
    }
    Set<String> omitted = tableNames(modelRows);
    omitted.removeAll(tableNames(keepRows));
    keepRows.removeIf(row -> !removeOmittedTables(row, omitted));
    return keepRows;
  }

  private static Set<String> tableNames(List<Row> rows) {
    return rows.stream().map(row -> row.getString(TABLE_NAME)).collect(Collectors.toSet());
  }

  /**
   * Returns false for a module column that has no modules left: an empty list allows all modules
   */
  private static boolean removeOmittedTables(Row row, Set<String> omitted) {
    if (row.notEmpty(TABLE_EXTENDS) && !row.notEmpty(REF_SCHEMA)) {
      String[] parents = without(row.getStringArray(TABLE_EXTENDS), omitted);
      if (parents.length > 0) {
        row.setStringArray(TABLE_EXTENDS, parents);
      }
    }
    if (isModuleColumn(row) && row.notEmpty(ALLOWED_VALUES)) {
      String[] modules = without(row.getStringArray(ALLOWED_VALUES), omitted);
      row.setStringArray(ALLOWED_VALUES, modules);
      return modules.length > 0;
    }
    return true;
  }

  private static String[] without(String[] names, Set<String> omitted) {
    return Arrays.stream(names).filter(name -> !omitted.contains(name)).toArray(String[]::new);
  }

  private static boolean isModuleColumn(Row row) {
    return row.notEmpty(COLUMN_TYPE)
        && ColumnType.valueOf(row.getString(COLUMN_TYPE).toUpperCase().trim()).isModule();
  }
}
