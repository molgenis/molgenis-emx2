package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.castNull;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.concat;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.when;
import static org.jooq.impl.SQLDataType.INTEGER;
import static org.jooq.impl.SQLDataType.VARCHAR;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import org.jooq.CaseConditionStep;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.SelectGroup;

/**
 * The groups that a {@code _by} names itself. A group has the number of its place in the query, and
 * the group for all other values comes last. A value in no group has no number.
 */
final class CubeNamedGroups {

  static final String KEY_SEPARATOR = ", ";

  private final List<SelectGroup> groups;
  private final List<List<String>> valuesPerGroup = new ArrayList<>();
  private final Integer numberWithoutValue;
  private final String other;

  /**
   * @param toSqlText from a value as the answer names it, to its text in SQL
   */
  CubeNamedGroups(
      List<SelectGroup> groups, @Nullable String other, UnaryOperator<String> toSqlText) {
    this.groups = requireNonNull(groups);
    this.other = other;
    checkNames();
    Map<String, Integer> numberPerValue = new LinkedHashMap<>();
    for (int number = 0; number < groups.size(); number++) {
      Set<String> values = new HashSet<>();
      for (String value : groups.get(number).values()) {
        String text = value == null ? null : toSqlText.apply(value);
        Integer earlier = numberPerValue.putIfAbsent(text, number);
        if (earlier != null && earlier != number) {
          throw new MolgenisException(
              "Value '%s' is in two groups of one '_by': '%s' and '%s'"
                  .formatted(value, groups.get(earlier).name(), groups.get(number).name()));
        }
        if (text != null) {
          values.add(text);
        }
      }
      valuesPerGroup.add(values.stream().sorted().toList());
    }
    this.numberWithoutValue = numberPerValue.get(null);
  }

  private void checkNames() {
    Set<String> names = new HashSet<>();
    groups.forEach(group -> checkIsNewName(names, group.name()));
    if (other != null) {
      checkIsNewName(names, other);
    }
  }

  private static void checkIsNewName(Set<String> names, String name) {
    if (!names.add(name)) {
      throw new MolgenisException("One '_by' has two groups with the name '" + name + "'");
    }
  }

  boolean collectsOtherValues() {
    return other != null;
  }

  /** The number of the group that names this value, or null. A value can be a key of more parts. */
  Field<Integer> numberOf(List<? extends Field<?>> value) {
    Field<String> text = toText(value);
    CaseConditionStep<Integer> result = null;
    for (int number = 0; number < groups.size(); number++) {
      if (!valuesPerGroup.get(number).isEmpty()) {
        Condition isInGroup = text.in(inlined(valuesPerGroup.get(number)));
        result =
            result == null
                ? when(isInGroup, inline(number))
                : result.when(isInGroup, inline(number));
      }
    }
    return result == null ? castNull(INTEGER) : result;
  }

  /** Each part of the value, or null when a group names it. */
  List<Field<?>> partsOutsideGroups(List<? extends Field<?>> value) {
    List<String> grouped = valuesPerGroup.stream().flatMap(List::stream).toList();
    if (grouped.isEmpty()) {
      return List.copyOf(value);
    }
    Condition isOutside = toText(value).notIn(inlined(grouped));
    List<Field<?>> result = new ArrayList<>();
    value.forEach(part -> result.add(when(isOutside, part)));
    return result;
  }

  /** The number of the group for all values that no group names. */
  Field<Integer> numberOfOther() {
    return inline(groups.size());
  }

  Field<Integer> orNumberWithoutValue(Field<Integer> number, Condition hasNoValue) {
    return numberWithoutValue == null
        ? number
        : coalesce(number, when(hasNoValue, inline(numberWithoutValue)));
  }

  Map<String, Object> toNameAndLabel(int number) {
    String name = number == groups.size() ? other : groups.get(number).name();
    String label = number == groups.size() ? null : groups.get(number).label();
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("name", name);
    result.put("label", label == null ? name : label);
    return result;
  }

  void checkIsNoGroupName(Object nameOfValue) {
    if (groups.stream().anyMatch(group -> group.name().equals(nameOfValue))) {
      throw new MolgenisException(
          "Group '%s' of '_by' has the name of a value that is not in that group"
              .formatted(nameOfValue));
    }
  }

  private static Field<String> toText(List<? extends Field<?>> value) {
    List<Field<?>> result = new ArrayList<>();
    for (Field<?> part : value) {
      if (!result.isEmpty()) {
        result.add(inline(KEY_SEPARATOR));
      }
      result.add(part.cast(VARCHAR));
    }
    return result.size() == 1
        ? value.getFirst().cast(VARCHAR)
        : concat(result.toArray(Field<?>[]::new));
  }

  /** Not as parameters, because "group by" must repeat the same text. */
  private static List<? extends Field<String>> inlined(List<String> values) {
    return values.stream().map(DSL::inline).toList();
  }
}
