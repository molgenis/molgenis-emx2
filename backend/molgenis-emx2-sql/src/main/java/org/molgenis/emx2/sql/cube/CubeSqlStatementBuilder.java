package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.castNull;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.orderBy;
import static org.jooq.impl.DSL.rowNumber;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.SQLDataType.BOOLEAN;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.SelectOrderByStep;
import org.jooq.SelectQuery;
import org.jooq.SelectSelectStep;
import org.jooq.Table;
import org.jooq.impl.DSL;

/**
 * One statement for the groups and their subtotals, so that PostgreSQL reads the rows once. The
 * column {@link #SELECTION_NUMBER} is 0 for the groups, and then counts the subtotals.
 */
class CubeSqlStatementBuilder {

  static final String SELECTION_NUMBER = "_selection";
  private static final String POSITION = "_position";

  /** One group more than allowed, to notice that there are too many. */
  private static final int ONE_TOO_MANY = CubeSettings.MAX_GROUPS + 1;

  private final CubeSqlBuilder groups;
  private final List<CubeSqlBuilder> subtotals;

  CubeSqlStatementBuilder(List<CubeSqlBuilder> groupsAndSubtotals) {
    this.groups = groupsAndSubtotals.getFirst();
    this.subtotals = groupsAndSubtotals.subList(1, groupsAndSubtotals.size());
  }

  /** The lookup per link set is a nested loop, so PostgreSQL must be free to use one. */
  boolean hasLinkSets() {
    return groups.plan().linkSets() != null
        || subtotals.stream().anyMatch(subtotal -> subtotal.plan().linkSets() != null);
  }

  Select<Record> toJooqSelect(DSLContext jooq) {
    return subtotals.isEmpty() ? selectGroups(jooq) : selectGroupsAndSubtotals(jooq);
  }

  private Select<Record> selectGroups(DSLContext jooq) {
    SelectQuery<Record> result =
        groups
            .withCtes(jooq)
            .select(groups.resultFields())
            .select(inline(0).as(SELECTION_NUMBER))
            .from(groups.resultRows())
            .orderBy(groups.orderFields())
            .getQuery();
    int limit = groups.plan().selection().limit();
    result.addLimit(limit > 0 ? Math.min(limit, ONE_TOO_MANY) : ONE_TOO_MANY);
    if (groups.plan().selection().offset() > 0) {
      result.addOffset(groups.plan().selection().offset());
    }
    return result;
  }

  private Select<Record> selectGroupsAndSubtotals(DSLContext jooq) {
    Set<String> columns = new LinkedHashSet<>(columnNames(groups));
    subtotals.forEach(subtotal -> columns.addAll(columnNames(subtotal)));
    // the groups come first and give each column its type. They lack only columns "has_..."
    SelectOrderByStep<Record> result =
        groups
            .withCtes(jooq)
            .select(numberedFields(groups, 0, columns, castNull(BOOLEAN)))
            .from(rowsWithPosition(groups, select(fieldsWithPosition(groups))));
    Map<Name, Set<Name>> dimensionsInGroups = groups.plan().dimensionsPerListTable();
    for (int i = 0; i < subtotals.size(); i++) {
      CubeSqlBuilder subtotal = subtotals.get(i);
      SelectSelectStep<Record> ownRows =
          DSL.with(subtotal.ctesOfSubtotal(dimensionsInGroups))
              .select(fieldsWithPosition(subtotal));
      result =
          result.unionAll(
              select(numberedFields(subtotal, i + 1, columns, inline((Object) null)))
                  .from(rowsWithPosition(subtotal, ownRows)));
    }
    return result.orderBy(field(name(SELECTION_NUMBER)), field(name(POSITION))).limit(ONE_TOO_MANY);
  }

  private static List<String> columnNames(CubeSqlBuilder builder) {
    return builder.resultFields().stream().map(Field::getName).toList();
  }

  /** Each part of a union needs the same columns, so a column that this part lacks is empty. */
  private static List<Field<?>> numberedFields(
      CubeSqlBuilder builder, int selectionNumber, Set<String> columns, Field<?> empty) {
    Set<String> own = Set.copyOf(columnNames(builder));
    List<Field<?>> result = new ArrayList<>();
    result.add(inline(selectionNumber).as(SELECTION_NUMBER));
    result.add(field(name(POSITION)));
    columns.forEach(
        column -> result.add(own.contains(column) ? field(name(column)) : empty.as(column)));
    return result;
  }

  private static List<Field<?>> fieldsWithPosition(CubeSqlBuilder builder) {
    List<Field<?>> result = new ArrayList<>(builder.resultFields());
    result.add(rowNumber().over(orderBy(builder.orderFields())).as(POSITION));
    return result;
  }

  private static Table<?> rowsWithPosition(
      CubeSqlBuilder builder, SelectSelectStep<Record> select) {
    return select.from(builder.resultRows()).asTable("ordered_rows");
  }
}
