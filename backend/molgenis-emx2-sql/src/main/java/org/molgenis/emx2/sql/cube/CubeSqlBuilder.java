package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.condition;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.lateral;
import static org.jooq.impl.DSL.list;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectDistinct;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.trueCondition;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.SqlQuery.refJoinCondition;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;
import static org.molgenis.emx2.sql.cube.CubeField.Dimension.Kind.ELEMENT;
import static org.molgenis.emx2.sql.cube.CubeField.Dimension.Kind.HAS;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.SelectQuery;
import org.jooq.SortField;
import org.jooq.Table;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Reference;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.sql.cube.CubeField.Dimension;
import org.molgenis.emx2.sql.cube.CubeField.Label;
import org.molgenis.emx2.sql.cube.CubeField.Measure;

/**
 * Writes a cube as one SQL statement. Each list step is a CTE without repeats, so joining the steps
 * to the root gives a root one row per group. The statement counts those rows, counts each linked
 * table on its own, and joins the labels to the finished groups.
 */
class CubeSqlBuilder {

  private final CubeSelection selection;
  private final CubeTable root;
  private final SqlQuery filters;
  private final String groups;
  private final String countedRows;
  private final String elements;
  private final Map<CubeTable, String> countedTables = new LinkedHashMap<>();
  private final Map<ListStep, CommonTableExpression<?>> listSteps = new LinkedHashMap<>();

  /**
   * One CTE. A list that leads to a counted table has another CTE for that count, which also
   * returns the key of each counted row.
   */
  private record ListStep(CubeTable list, CubeTable counted) {}

  /**
   * @param filters writes every filter and search
   */
  CubeSqlBuilder(CubeSelection selection, SqlQuery filters) {
    this.selection = selection;
    this.root = selection.root();
    this.filters = filters;
    this.groups = selection.uniqueAlias("groups");
    this.countedRows = selection.uniqueAlias("counted_rows");
    this.elements = selection.uniqueAlias("elements");
    for (CubeTable table : root.withLinkedTables()) {
      if (table != root && !table.measures().isEmpty()) {
        countedTables.put(table, selection.uniqueAlias(table.name() + "_counts"));
      }
    }
  }

  Select<Record> cubeSelect(DSLContext jooq) {
    List<CommonTableExpression<?>> counts = new ArrayList<>();
    counts.add(name(groups).as(rootCountSelect()));
    countedTables.forEach(
        (counted, alias) -> counts.add(name(alias).as(sharedRowCountSelect(counted))));

    List<CommonTableExpression<?>> steps = new ArrayList<>(listSteps.values());
    steps.addAll(counts);
    SelectQuery<Record> cube =
        jooq.with(steps)
            .select(answerFields())
            .from(labelJoins(countJoins(table(name(groups)))))
            .orderBy(orderFields())
            .getQuery();
    if (selection.limit() > 0) {
      cube.addLimit(selection.limit());
    }
    if (selection.offset() > 0) {
      cube.addOffset(selection.offset());
    }
    return cube;
  }

  /** Counts the roots per group. The joined steps hold each root once per group. */
  private Select<Record> rootCountSelect() {
    List<Field<?>> dimensions = new ArrayList<>();
    List<Field<?>> fields = new ArrayList<>();
    for (Dimension dimension : root.dimensions()) {
      dimensions.add(dimensionField(root, dimension));
      fields.add(dimensionField(root, dimension).as(name(dimension.name())));
    }
    for (Measure measure : root.measures()) {
      fields.add(measureField(measure, name(root.name(), measure.column())));
    }
    return select(fields).from(joinedRows(root, null)).groupBy(dimensions);
  }

  /** Counts the rows of a linked table, each once per group, also when several roots share it. */
  private Select<Record> sharedRowCountSelect(CubeTable counted) {
    List<Dimension> columns = new ArrayList<>(root.dimensions());
    columns.addAll(counted.countedColumns());
    Table<?> rows =
        selectDistinct(dimensionFields(root, columns))
            .from(joinedRows(root, counted))
            .where(dimensionField(root, counted.rowKey().getFirst()).isNotNull())
            .asTable(name(countedRows));

    List<Field<?>> dimensions = columnsOf(countedRows, root.dimensions());
    List<Field<?>> fields = new ArrayList<>(dimensions);
    for (Measure measure : counted.measures()) {
      Name column =
          measure.isRowCount()
              ? null
              : name(countedRows, counted.measuredColumn(measure.column()).name());
      fields.add(measureField(measure, column));
    }
    return select(fields).from(rows).groupBy(dimensions);
  }

  private static Field<?> measureField(Measure measure, Name column) {
    Field<?> result =
        switch (measure.function()) {
          case COUNT, EXISTS, RANGE -> count();
          case SUM -> field("sum({0})", column);
          case AVG -> field("avg({0})", column);
        };
    return result.as(name(measure.name()));
  }

  /** The rows of a table, joined to what the cube reads behind its links. */
  private Table<?> joinedRows(CubeTable table, CubeTable counted) {
    Table<?> rows = filteredRows(table);
    for (CubeTable linked : table.links()) {
      if (!linked.hasDimensions() && !linked.leadsTo(counted)) {
        continue;
      }
      if (linked.isList()) {
        rows = rows.leftJoin(listStep(linked, counted)).on(sameParent(linked));
      } else if (linked.isRequired()) {
        rows = rows.join(joinedRows(linked, counted)).on(refCondition(linked));
      } else {
        rows = rows.leftJoin(joinedRows(linked, counted)).on(refCondition(linked));
      }
    }
    for (CubeField selected : table.fields().values()) {
      if (selected instanceof Dimension dimension && dimension.kind() == ELEMENT) {
        rows = rows.leftJoin(lateral(distinctElements(dimension))).on(trueCondition());
      }
    }
    return rows;
  }

  private Table<?> filteredRows(CubeTable table) {
    String[] searchTerms = table.isRoot() ? selection.searchTerms() : new String[0];
    if (!table.hasFilter() && searchTerms.length == 0) {
      return tableWithInheritanceJoin(table.metadata()).as(name(table.name()));
    }
    return filters
        .filteredRows((SqlTableMetadata) table.metadata(), "rows", table.filter(), searchTerms)
        .asTable(name(table.name()));
  }

  private static Table<?> distinctElements(Dimension array) {
    return selectDistinct(
            field(UNNEST_0, name(array.table().name(), array.column())).as(name(array.column())))
        .asTable(name(array.alias()));
  }

  /** The CTE of a list, under the alias of the list. Writes it, after the steps below it. */
  private Table<?> listStep(CubeTable list, CubeTable counted) {
    ListStep step = new ListStep(list, list.leadsTo(counted) ? counted : null);
    if (!listSteps.containsKey(step)) {
      Select<Record> select = listStepSelect(list, step.counted());
      boolean isFirst = listSteps.keySet().stream().noneMatch(other -> other.list() == list);
      String cteName = isFirst ? list.name() : selection.uniqueAlias(list.name());
      listSteps.put(step, name(cteName).as(select));
    }
    Name cteName = listSteps.get(step).getQualifiedName();
    return cteName.last().equals(list.name())
        ? table(cteName)
        : table(cteName).as(name(list.name()));
  }

  /** Per parent row: whether the list has rows, and their dimensions, without repeats. */
  private Select<Record> listStepSelect(CubeTable list, CubeTable counted) {
    List<Dimension> columns = new ArrayList<>(list.dimensions());
    if (counted != null) {
      columns.addAll(counted.countedColumns());
    }
    Table<?> rows = joinedRows(list, counted);
    if (list.link().isRefArray()) {
      rows = arrayElements(list).join(rows).on(elementCondition(list));
    }
    List<Field<?>> fields = new ArrayList<>(parentKeyFields(list));
    fields.addAll(dimensionFields(list, columns));
    return selectDistinct(fields).from(rows);
  }

  private List<Field<?>> parentKeyFields(CubeTable list) {
    if (list.link().isRefArray()) {
      return columnsOf(elements, list.parent().rowKey());
    }
    Column refBack = list.link().getRefBackColumn();
    List<Field<?>> result = new ArrayList<>();
    for (Dimension key : list.parent().rowKey()) {
      for (Reference reference : refBack.getReferences()) {
        if (reference.getReferencedColumnName().equals(key.column())) {
          Field<?> column = field(name(list.name(), reference.getColumnName()));
          result.add(elementOf(reference, refBack, column).as(name(key.name())));
        }
      }
    }
    return result;
  }

  /** One row per element of a ref_array, with the key of the row that holds the array. */
  private Table<?> arrayElements(CubeTable list) {
    List<Field<?>> fields = new ArrayList<>();
    for (Dimension key : list.parent().rowKey()) {
      fields.add(field(name(key.column())).as(name(key.name())));
    }
    for (Reference reference : list.link().getReferences()) {
      Field<?> column = field(name(reference.getColumnName()));
      fields.add(
          elementOf(reference, list.link(), column).as(name(reference.getReferencedColumnName())));
    }
    return select(fields)
        .from(tableWithInheritanceJoin(list.link().getTable()))
        .asTable(name(elements));
  }

  private static Field<?> elementOf(Reference reference, Column column, Field<?> field) {
    return column.isRefArray() && !reference.isOverlappingRef() ? field(UNNEST_0, field) : field;
  }

  private Condition elementCondition(CubeTable list) {
    return and(
        list.link().getReferences().stream()
            .map(Reference::getReferencedColumnName)
            .map(column -> sameValue(name(list.name(), column), name(elements, column)))
            .toList());
  }

  private static Condition sameParent(CubeTable list) {
    CubeTable parent = list.parent();
    return and(
        parent.rowKey().stream()
            .map(key -> sameValue(name(list.name(), key.name()), name(key.alias(), key.column())))
            .toList());
  }

  private static Condition refCondition(CubeTable linked) {
    return refJoinCondition(
        linked.link(), linked.parent().name(), linked.name(), UnaryOperator.identity());
  }

  private static Condition sameValue(Name left, Name right) {
    return field(left).eq(field(right));
  }

  private static List<Field<?>> dimensionFields(CubeTable step, List<Dimension> dimensions) {
    List<Field<?>> result = new ArrayList<>();
    dimensions.forEach(d -> result.add(dimensionField(step, d).as(name(d.name()))));
    return result;
  }

  /** Where a step reads a dimension: from a list step below it, or from a row it joins itself. */
  private static Field<?> dimensionField(CubeTable step, Dimension dimension) {
    CubeTable list = step.firstListTowards(dimension.table());
    if (list != null) {
      return field(name(list.name(), dimension.name()));
    }
    if (dimension.kind() == HAS && dimension.table().isList()) {
      return inline(true);
    }
    Field<?> column = field(name(dimension.alias(), dimension.column()));
    return dimension.kind() == HAS ? field(column.isNotNull()) : column;
  }

  private static List<Field<?>> columnsOf(String alias, List<Dimension> dimensions) {
    List<Field<?>> result = new ArrayList<>();
    dimensions.forEach(dimension -> result.add(field(name(alias, dimension.name()))));
    return result;
  }

  private Table<?> countJoins(Table<?> answer) {
    Table<?> result = answer;
    for (String counts : countedTables.values()) {
      result = result.leftJoin(table(name(counts))).on(sameGroup(counts));
    }
    return result;
  }

  private Condition sameGroup(String counts) {
    if (!root.hasDimensions()) {
      return trueCondition();
    }
    // records compare nulls as equal and allow a merge join, which "is not distinct from" does not
    return condition(
        "cast(row({0}) as record) = cast(row({1}) as record)",
        list(columnsOf(groups, root.dimensions())), list(columnsOf(counts, root.dimensions())));
  }

  private Table<?> labelJoins(Table<?> answer) {
    Table<?> result = answer;
    for (CubeTable labelled : root.withLinkedTables()) {
      if (!labelled.groupKey().isEmpty()) {
        result =
            result
                .leftJoin(tableWithInheritanceJoin(labelled.metadata()).as(name(labelled.name())))
                .on(
                    and(
                        labelled.groupKey().stream()
                            .map(
                                key ->
                                    sameValue(
                                        name(labelled.name(), key.column()),
                                        name(groups, key.name())))
                            .toList()));
      }
    }
    return result;
  }

  private List<Field<?>> answerFields() {
    List<Field<?>> result = new ArrayList<>(columnsOf(groups, root.dimensions()));
    root.measures().forEach(measure -> result.add(field(name(groups, measure.name()))));
    countedTables.forEach(
        (counted, alias) ->
            counted.measures().forEach(measure -> result.add(sharedMeasure(alias, measure))));
    for (CubeTable table : root.withLinkedTables()) {
      for (CubeField selected : table.fields().values()) {
        if (selected instanceof Label label) {
          result.add(field("to_jsonb({0})", labelField(label)).as(name(label.name())));
        }
      }
    }
    return result;
  }

  private static Field<?> sharedMeasure(String counts, Measure measure) {
    Field<?> value = field(name(counts, measure.name()));
    return (measure.isRowCount() ? coalesce(value, inline(0L)) : value).as(name(measure.name()));
  }

  private static Field<?> labelField(Label label) {
    return field(name(label.table().name(), label.column()));
  }

  /** First as the query asks, then by the dimensions. */
  private List<SortField<?>> orderFields() {
    List<SortField<?>> result = new ArrayList<>();
    selection.orderBy().forEach((field, order) -> result.add(sorted(orderField(field), order)));
    for (Dimension dimension : root.dimensions()) {
      Order order = dimension.kind() == HAS ? Order.DESC : Order.ASC;
      result.add(sorted(orderField(dimension), order));
    }
    return result;
  }

  private Field<?> orderField(CubeField selected) {
    return switch (selected) {
      case Dimension dimension -> field(name(groups, dimension.name()));
      case Label label -> labelField(label);
      case Measure measure -> field(name(measure.name()));
      default -> throw new IllegalArgumentException("A cube cannot be ordered by " + selected);
    };
  }

  private static SortField<?> sorted(Field<?> field, Order order) {
    return (order == Order.DESC ? field.desc() : field.asc()).nullsLast();
  }
}
