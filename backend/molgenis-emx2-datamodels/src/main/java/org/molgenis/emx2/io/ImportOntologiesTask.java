package org.molgenis.emx2.io;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import org.molgenis.emx2.*;
import org.molgenis.emx2.datamodels.profiles.PostProcessProfiles;
import org.molgenis.emx2.io.emx2.Emx2;
import org.molgenis.emx2.io.readers.CsvTableReader;
import org.molgenis.emx2.io.tablestore.InMemoryTableStore;
import org.molgenis.emx2.io.tablestore.TableStore;
import org.molgenis.emx2.tasks.Task;

/**
 * Imports ontology data and semantics into a schema, skipping tables whose classpath CSV has not
 * changed since the last import. Staleness is detected by comparing SHA-256 checksums of the CSV
 * files against checksums stored in table/schema settings.
 */
public class ImportOntologiesTask extends Task {

  static final String CSV_CHECKSUM_SETTING = "mg_csv_checksum";
  private static final String NAME = "name";
  private static final String PARENT = "parent";
  private static final String PROFILES = "profiles";

  private final Schema schema;
  private final TableStore store;
  private final String ontologyLocation;
  private final String semanticsLocation;
  private final Set<String> profileTags;

  public ImportOntologiesTask(
      Schema schema, TableStore store, String ontologyLocation, String semanticsLocation) {
    this(schema, store, ontologyLocation, semanticsLocation, Set.of());
  }

  public ImportOntologiesTask(
      Schema schema,
      TableStore store,
      String ontologyLocation,
      String semanticsLocation,
      Collection<String> profileTags) {
    super("Import ontologies from profile");
    this.schema = schema;
    this.store = store;
    this.ontologyLocation = ontologyLocation;
    this.semanticsLocation = semanticsLocation;
    this.profileTags = Set.copyOf(profileTags);
  }

  @Override
  public void run() {
    this.start();
    importOntologyData();
    createOntologySchema();
    this.complete();
  }

  private void importOntologyData() {
    for (Table table : schema.getTablesSorted()) {
      String tableName = table.getName();
      if (!store.containsTable(tableName)) {
        continue;
      }
      String csvPath = ontologyLocation + "/" + tableName + ".csv";
      String plainChecksum = computeClasspathResourceChecksum(csvPath);
      List<Row> rows = ontologyRowsWithProfiles(table, tableName);
      Set<String> leftOut = rows == null ? Set.of() : termsLeftOut(tableName, rows);
      String newChecksum =
          leftOut.isEmpty() ? plainChecksum : leftOutChecksum(plainChecksum, leftOut);
      String storedChecksum = table.getMetadata().getSetting(CSV_CHECKSUM_SETTING);
      if (Objects.equals(storedChecksum, newChecksum)
          || Objects.equals(storedChecksum, plainChecksum)) {
        this.addSubTask("Ontology " + tableName + ": up to date, skipped").setSkipped();
        continue;
      }
      ImportTableTask importTableTask =
          new ImportTableTask(
              rows == null ? store : storeWithoutLeftOut(tableName, rows, leftOut), table, false);
      this.addSubTask(importTableTask);
      importTableTask.run();
      // checksum is persisted within the outer transaction in ImportProfileTask.run();
      // if that transaction rolls back, the checksum is not stored and re-import will occur on
      // retry
      table.getMetadata().setSetting(CSV_CHECKSUM_SETTING, newChecksum);
    }
  }

  /** Returns the rows of an ontology file that has a profiles column, otherwise null. */
  @Nullable
  private List<Row> ontologyRowsWithProfiles(Table table, String tableName) {
    if (!table.getMetadata().getTableType().equals(TableType.ONTOLOGIES)) {
      return null;
    }
    Iterator<Row> first = store.readTable(tableName).iterator();
    if (!first.hasNext() || !first.next().containsName(PROFILES)) {
      return null;
    }
    List<Row> rows = new ArrayList<>();
    store.readTable(tableName).forEach(rows::add);
    return rows;
  }

  private Set<String> termsLeftOut(String tableName, List<Row> rows) {
    Set<String> leftOut = new HashSet<>();
    boolean grew = true;
    while (grew) {
      grew = false;
      for (Row row : rows) {
        if ((isNotForProfile(tableName, row) || leftOut.contains(row.getString(PARENT)))
            && leftOut.add(row.getString(NAME))) {
          grew = true;
        }
      }
    }
    return leftOut;
  }

  private boolean isNotForProfile(String tableName, Row row) {
    List<String> profiles = PostProcessProfiles.csvStringToList(row.getString(PROFILES));
    boolean leavesOut = profiles.stream().anyMatch(p -> p.startsWith("-"));
    if (leavesOut && !profiles.stream().allMatch(p -> p.startsWith("-"))) {
      throw new MolgenisException(
          "Ontology "
              + tableName
              + ", term '"
              + row.getString(NAME)
              + "': profiles must hold either only included names or only names that start with '-', but holds '"
              + row.getString(PROFILES)
              + "'");
    }
    if (profileTags.isEmpty() || profiles.isEmpty()) {
      return false;
    }
    if (leavesOut) {
      return profiles.stream().anyMatch(p -> profileTags.contains(p.substring(1)));
    }
    return profiles.stream().noneMatch(profileTags::contains);
  }

  private TableStore storeWithoutLeftOut(String tableName, List<Row> rows, Set<String> leftOut) {
    List<Row> kept = rows.stream().filter(row -> !leftOut.contains(row.getString(NAME))).toList();
    kept.forEach(row -> row.clear(PROFILES));
    TableStore source = new InMemoryTableStore();
    Set<String> columns = new LinkedHashSet<>();
    kept.forEach(row -> columns.addAll(row.getColumnNames()));
    source.writeTable(tableName, List.copyOf(columns), kept);
    return source;
  }

  private String leftOutChecksum(String plainChecksum, Set<String> leftOut) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      String input = plainChecksum + leftOut.stream().sorted().collect(Collectors.joining("\n"));
      return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new MolgenisException("Checksum computation failed: " + e.getMessage(), e);
    }
  }

  // Always applied (no checksum caching) because the semantics CSV is global but filtered
  // per-schema, so a checksum on the shared ontology schema would incorrectly skip semantics
  // for ontology tables not yet seen. The migrate() here is metadata-only (no AccessExclusiveLock).
  private void createOntologySchema() {
    URL dirURL = getClass().getResource(semanticsLocation);
    if (dirURL == null) {
      throw new MolgenisException(
          "Import failed: File " + semanticsLocation + " doesn't exist in classpath");
    }
    Set<String> tablesToUpdate = new HashSet<>();
    for (TableMetadata tableMetadata : schema.getMetadata().getTables()) {
      if (tableMetadata.getTableType().equals(TableType.ONTOLOGIES)) {
        tablesToUpdate.add(tableMetadata.getTableName());
      }
    }
    List<Row> keepRows = new ArrayList<>();
    try (InputStreamReader reader =
        new InputStreamReader(
            Objects.requireNonNull(getClass().getResourceAsStream(semanticsLocation)))) {
      for (Row row : CsvTableReader.read(reader)) {
        if (tablesToUpdate.contains(row.getString("tableName"))) {
          keepRows.add(row);
        }
      }
    } catch (IOException e) {
      throw new MolgenisException("Import ontologies task failed: " + e.getMessage(), e);
    }
    schema.migrate(Emx2.fromRowList(keepRows));
  }

  /** Compute SHA-256 checksum of a classpath resource, returned as hex string. */
  static String computeClasspathResourceChecksum(String resourcePath) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (InputStream is = ImportOntologiesTask.class.getResourceAsStream(resourcePath)) {
        if (is == null) {
          throw new MolgenisException(
              "Checksum failed: resource " + resourcePath + " not found on classpath");
        }
        try (DigestInputStream dis = new DigestInputStream(is, digest)) {
          // reading through to compute digest
          dis.transferTo(OutputStream.nullOutputStream());
        }
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException | IOException e) {
      throw new MolgenisException("Checksum computation failed: " + e.getMessage(), e);
    }
  }
}
