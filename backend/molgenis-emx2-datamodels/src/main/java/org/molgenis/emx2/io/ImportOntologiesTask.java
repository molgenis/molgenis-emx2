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
import javax.annotation.Nullable;
import org.molgenis.emx2.*;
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
  static final String TAGS = "tags";
  private static final String NAME = "name";
  private static final String PARENT = "parent";

  private final Schema schema;
  private final TableStore store;
  private final String ontologyLocation;
  private final String semanticsLocation;
  private final List<String> omitTags;

  public ImportOntologiesTask(
      Schema schema, TableStore store, String ontologyLocation, String semanticsLocation) {
    this(schema, store, ontologyLocation, semanticsLocation, List.of());
  }

  public ImportOntologiesTask(
      Schema schema,
      TableStore store,
      String ontologyLocation,
      String semanticsLocation,
      Collection<String> omitTags) {
    super("Import ontologies from profile");
    this.schema = schema;
    this.store = store;
    this.ontologyLocation = ontologyLocation;
    this.semanticsLocation = semanticsLocation;
    this.omitTags = omitTags.stream().sorted().toList();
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
      boolean filtered =
          !omitTags.isEmpty() && table.getMetadata().getTableType().equals(TableType.ONTOLOGIES);
      List<Row> keptRows = filtered ? rowsWithoutOmittedTerms(tableName) : null;
      String newChecksum = keptRows == null ? plainChecksum : omitChecksum(plainChecksum);
      String storedChecksum = table.getMetadata().getSetting(CSV_CHECKSUM_SETTING);
      if (Objects.equals(storedChecksum, newChecksum)
          || Objects.equals(storedChecksum, plainChecksum)) {
        this.addSubTask("Ontology " + tableName + ": up to date, skipped").setSkipped();
        continue;
      }
      TableStore source = store;
      if (keptRows != null) {
        source = new InMemoryTableStore();
        List<String> columns =
            keptRows.isEmpty() ? List.of() : List.copyOf(keptRows.get(0).getColumnNames());
        source.writeTable(tableName, columns, keptRows);
      }
      ImportTableTask importTableTask = new ImportTableTask(source, table, false);
      this.addSubTask(importTableTask);
      importTableTask.run();
      // checksum is persisted within the outer transaction in ImportProfileTask.run();
      // if that transaction rolls back, the checksum is not stored and re-import will occur on
      // retry
      table.getMetadata().setSetting(CSV_CHECKSUM_SETTING, newChecksum);
    }
  }

  /** Returns the rows that load, or null when the table omits no term. */
  @Nullable
  private List<Row> rowsWithoutOmittedTerms(String tableName) {
    List<Row> rows = new ArrayList<>();
    for (Row row : store.readTable(tableName)) {
      if (!row.containsName(TAGS)) {
        return null;
      }
      rows.add(row);
    }
    Set<String> omittedNames = new HashSet<>();
    boolean grew = true;
    while (grew) {
      grew = false;
      for (Row row : rows) {
        if ((hasOmittedTag(row) || omittedNames.contains(row.getString(PARENT)))
            && omittedNames.add(row.getString(NAME))) {
          grew = true;
        }
      }
    }
    return omittedNames.isEmpty()
        ? null
        : rows.stream().filter(row -> !omittedNames.contains(row.getString(NAME))).toList();
  }

  private boolean hasOmittedTag(Row row) {
    String[] tags = row.getStringArray(TAGS);
    return tags != null && Arrays.stream(tags).anyMatch(omitTags::contains);
  }

  private String omitChecksum(String plainChecksum) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of()
          .formatHex(digest.digest((plainChecksum + omitTags).getBytes(StandardCharsets.UTF_8)));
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
