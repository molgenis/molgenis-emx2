package org.molgenis.emx2.io.tablestore.processor;

import static org.molgenis.emx2.Constants.MG_DELETE;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.TableMetadata;

public class HeaderMapper {

  private final String tableName;
  private final Set<String> accepted;
  private final Map<String, String> mapped = new HashMap<>();
  private final Map<String, String> claimedBy = new HashMap<>();

  public HeaderMapper(TableMetadata metadata) {
    this.tableName = metadata.getTableName();
    this.accepted = Set.copyOf(acceptedNames(metadata));
  }

  public static List<String> acceptedNames(TableMetadata metadata) {
    List<String> names =
        new ArrayList<>(metadata.getDownloadColumnNames().stream().map(Column::getName).toList());
    names.add(MG_DELETE);
    return names;
  }

  public RowProcessor wrap(RowProcessor processor) {
    return (iterator, source) ->
        processor.process(
            new Iterator<>() {
              @Override
              public boolean hasNext() {
                return iterator.hasNext();
              }

              @Override
              public Row next() {
                return map(iterator.next());
              }
            },
            source);
  }

  public Row map(Row row) {
    Row result = new Row();
    row.getValueMap()
        .forEach(
            (name, value) ->
                result.getValueMap().put(mapped.computeIfAbsent(name, this::resolve), value));
    return result;
  }

  private String resolve(String header) {
    String target = accepted.contains(header) ? header : uniqueCaseMatch(header);
    if (!accepted.contains(target)) {
      return header;
    }
    String claimant = claimedBy.putIfAbsent(target, header);
    if (claimant != null && !claimant.equals(header)) {
      throw new MolgenisException(
          "Import of table '%s' failed: column headers '%s' and '%s' both match column '%s'"
              .formatted(tableName, claimant, header, target));
    }
    return target;
  }

  private String uniqueCaseMatch(String header) {
    String folded = header.toLowerCase(Locale.ROOT);
    List<String> candidates =
        accepted.stream()
            .filter(name -> name.toLowerCase(Locale.ROOT).equals(folded))
            .sorted()
            .toList();
    if (candidates.size() > 1) {
      throw new MolgenisException(
          "Import of table '%s' failed: column header '%s' matches more than one column: %s"
              .formatted(tableName, header, String.join(", ", candidates)));
    }
    return candidates.isEmpty() ? header : candidates.get(0);
  }
}
