package org.molgenis.emx2.web.lens;

import static org.molgenis.emx2.SelectColumn.s;
import static org.molgenis.emx2.SelectPath.path;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.SelectGroup;

/**
 * One stratifier as a dimension of a cube, with the Lens name of each group that the cube names; a
 * group with the name null is left out
 */
record LensChart(SelectColumn dimension, Map<String, String> lensNames) {
  static final String VALUE = "value";

  /** The last age group is open, because the bins of a cube are a list */
  static final int OLDEST = 120;

  /** Keeps the name of a group apart from a value that has the same name */
  private static final String GROUP = "lens code ";

  private static final String TERM = "name";

  static LensChart of(Schema schema, LensMapping.Key key) {
    if (key.yearsPerGroup() != null) {
      return ofYears(key, key.yearsPerGroup());
    }
    return key.isTermAttribute() ? ofTermAttribute(schema, key) : ofValues(key);
  }

  Optional<String> lensName(String group) {
    return lensNames.containsKey(group)
        ? Optional.ofNullable(lensNames.get(group))
        : Optional.of(group);
  }

  private static SelectColumn by(List<String> path) {
    return s("_by").as(VALUE).paths(path(String.join(".", path)));
  }

  private static LensChart ofValues(LensMapping.Key key) {
    if (key.isBinned()) {
      return withGroups(by(key.path()), emptyGroup(key), new HashMap<>());
    }
    Map<String, Set<String>> valuesPerCode = new TreeMap<>();
    claimValues(key).forEach((value, code) -> add(valuesPerCode, code, value));
    return withGroups(by(key.path()), valuesPerCode, new HashMap<>());
  }

  private static LensChart ofYears(LensMapping.Key key, int yearsPerGroup) {
    List<Integer> ages =
        IntStream.iterate(
                yearsPerGroup,
                age -> age <= Math.max(OLDEST, yearsPerGroup),
                age -> age + yearsPerGroup)
            .boxed()
            .toList();
    boolean isToday = key.kind() == LensMapping.Kind.AGE;
    LocalDate today = LocalDate.now(ZoneId.systemDefault());
    List<String> breaks =
        isToday
            ? ages.reversed().stream()
                .map(age -> LensRange.bornBefore(age, today).toString())
                .toList()
            : ages.stream().map(LensMatch.Years::period).toList();
    List<Integer> firstYears =
        isToday
            ? Stream.concat(ages.reversed().stream(), Stream.of(0)).toList()
            : Stream.concat(Stream.of(0), ages.stream()).toList();
    Map<String, String> names = new HashMap<>();
    for (int bin = 0; bin <= breaks.size(); bin++) {
      String lower = bin == 0 ? "" : breaks.get(bin - 1);
      String upper = bin == breaks.size() ? "" : breaks.get(bin);
      names.put(lower + "," + upper, String.valueOf(firstYears.get(bin)));
    }
    return withGroups(by(key.path()).breaks(breaks.toArray(String[]::new)), emptyGroup(key), names);
  }

  /** A cube groups by a term, so terms with one value of the attribute become one group */
  private static LensChart ofTermAttribute(Schema schema, LensMapping.Key key) {
    Column attribute = key.end();
    Map<String, String> codes = claimValues(key);
    Map<String, String> names = new HashMap<>();
    Map<String, Set<String>> termsPerName = new TreeMap<>();
    for (Row term :
        schema
            .getDatabase()
            .getSchema(attribute.getSchemaName())
            .getTable(attribute.getTableName())
            .query()
            .select(s(TERM), s(attribute.getName()))
            .retrieveRows()) {
      String value = term.getString(attribute.getName());
      if (value == null) {
        names.put(term.getString(TERM), null);
      } else {
        add(termsPerName, codes.getOrDefault(value, value), term.getString(TERM));
      }
    }
    if (codes.containsKey(null)) {
      add(termsPerName, codes.get(null), null);
    }
    Map<String, Set<String>> groups = new TreeMap<>();
    termsPerName.forEach(
        (name, terms) -> {
          if (terms.size() > 1 || terms.contains(null)) {
            groups.put(name, terms);
          } else {
            names.put(terms.iterator().next(), name);
          }
        });
    return withGroups(by(key.path().subList(0, key.path().size() - 1)), groups, names);
  }

  /**
   * Per value the first code that lists it; a value with the name of a code belongs to that code
   */
  private static Map<String, String> claimValues(LensMapping.Key key) {
    Map<String, String> codes = new HashMap<>();
    key.values().forEach((code, values) -> values.forEach(value -> codes.putIfAbsent(value, code)));
    key.values().keySet().forEach(code -> codes.putIfAbsent(code, code));
    return codes;
  }

  private static Map<String, Set<String>> emptyGroup(LensMapping.Key key) {
    Map<String, Set<String>> groups = new TreeMap<>();
    String code = claimValues(key).get(null);
    if (code != null) {
      add(groups, code, null);
    }
    return groups;
  }

  private static void add(Map<String, Set<String>> groups, String name, String value) {
    groups.computeIfAbsent(name, none -> new HashSet<>()).add(value);
  }

  private static LensChart withGroups(
      SelectColumn by, Map<String, Set<String>> valuesPerName, Map<String, String> lensNames) {
    List<SelectGroup> groups = new ArrayList<>();
    valuesPerName.forEach(
        (name, values) -> {
          groups.add(new SelectGroup(GROUP + name, null, new ArrayList<>(values)));
          lensNames.put(GROUP + name, name);
        });
    return new LensChart(
        groups.isEmpty() ? by : by.groups(groups.toArray(SelectGroup[]::new)), lensNames);
  }
}
