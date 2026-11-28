package org.molgenis.emx2.io.tablestore.processor;

import static org.molgenis.emx2.Constants.MG_DELETE;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.TableMetadata;

public class HeaderMapper {

  private final Set<String> accepted;
  private final Map<String, String> mapped = new HashMap<>();
  private final Map<String, String> claimedBy = new HashMap<>();

  public HeaderMapper(TableMetadata metadata) {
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
    resolveUnseen(row.getColumnNames());
    Row result = new Row();
    row.getValueMap().forEach((name, value) -> result.getValueMap().put(mapped.get(name), value));
    return result;
  }

  private void resolveUnseen(Set<String> headers) {
    List<String> unseen = headers.stream().filter(h -> !mapped.containsKey(h)).toList();
    for (String header : unseen) {
      if (accepted.contains(header)) {
        mapped.put(header, header);
        claimedBy.put(header, header);
      }
    }
    for (String header : unseen) {
      if (!mapped.containsKey(header)) {
        mapped.put(header, resolveByCase(header));
      }
    }
  }

  private String resolveByCase(String header) {
    String folded = header.toLowerCase(Locale.ROOT);
    List<String> candidates =
        accepted.stream()
            .filter(name -> name.toLowerCase(Locale.ROOT).equals(folded))
            .sorted()
            .toList();
    if (candidates.isEmpty()) {
      return header;
    }
    if (candidates.size() > 1) {
      throw new MolgenisException(
          "Column header '%s' matches more than one column by case: %s"
              .formatted(header, candidates.stream().collect(Collectors.joining(", "))));
    }
    String target = candidates.get(0);
    String claimant = claimedBy.putIfAbsent(target, header);
    if (claimant == null) {
      return target;
    }
    if (claimant.equals(target)) {
      return header;
    }
    throw new MolgenisException(
        "Column headers '%s' and '%s' both match column '%s' by case"
            .formatted(claimant, header, target));
  }
}
