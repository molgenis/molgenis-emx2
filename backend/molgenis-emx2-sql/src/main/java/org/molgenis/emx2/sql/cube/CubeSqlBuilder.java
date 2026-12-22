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
import static org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension.Kind.ELEMENT;
import static org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension.Kind.HAS;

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
import org.molgenis.emx2.sql.cube.SelectedField.SelectedAggregate;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedDimension;
import org.molgenis.emx2.sql.cube.SelectedField.SelectedLabel;

class CubeSqlBuilder {

  private final CubeSelection selection;
  private final SelectedTable root;
  private final SqlQuery filters;
  private final String groups;
  private final String countedRows;
  private final String elements;
  private final Map<SelectedTable, String> countedTables = new LinkedHashMap<>();
  private final Map<ListStep, CommonTableExpression<?>> listSteps = new LinkedHashMap<>();

  private record ListStep(SelectedTable list, SelectedTable counted) {}

  CubeSqlBuilder(CubeSelection selection, SqlQuery filters) {
    this.selection = selection;
    this.root = selection.root();
    this.filters = filters;
    this.groups = selection.uniqueTableAlias("groups");
    this.countedRows = selection.uniqueTableAlias("counted_rows");
    this.elements = selection.uniqueTableAlias("elements");
    for (SelectedTable table : root.withLinkedTables()) {
      if (table != root && !table.aggregates().isEmpty()) {
        countedTables.put(table, selection.uniqueTableAlias(table.name() + "_counts"));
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
            .select(resultFields())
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

  private Select<Record> rootCountSelect() {
    List<Field<?>> dimensions = new ArrayList<>();
    List<Field<?>> fields = new ArrayList<>();
    for (SelectedDimension dimension : root.dimensions()) {
      dimensions.add(dimensionField(root, dimension));
      fields.add(dimensionField(root, dimension).as(name(dimension.name())));
    }
    for (SelectedAggregate aggregate : root.aggregates()) {
      fields.add(aggregateField(aggregate, name(root.name(), aggregate.column())));
    }
    return select(fields).from(joinedRows(root, null)).groupBy(dimensions);
  }

  private Select<Record> sharedRowCountSelect(SelectedTable counted) {
    List<SelectedDimension> columns = new ArrayList<>(root.dimensions());
    columns.addAll(counted.countedColumns());
    Table<?> rows =
        selectDistinct(dimensionFields(root, columns))
            .from(joinedRows(root, counted))
            .where(dimensionField(root, counted.rowKey().getFirst()).isNotNull())
            .asTable(name(countedRows));

    List<Field<?>> dimensions = columnsOf(countedRows, root.dimensions());
    List<Field<?>> fields = new ArrayList<>(dimensions);
    for (SelectedAggregate aggregate : counted.aggregates()) {
      Name column =
          aggregate.isRowCount()
              ? null
              : name(countedRows, counted.aggregateColumn(aggregate.column()).name());
      fields.add(aggregateField(aggregate, column));
    }
    return select(fields).from(rows).groupBy(dimensions);
  }

  private static Field<?> aggregateField(SelectedAggregate aggregate, Name column) {
    Field<?> result =
        switch (aggregate.function()) {
          case COUNT, EXISTS, RANGE -> count();
          case SUM -> field("sum({0})", column);
          case AVG -> field("avg({0})", column);
        };
    return result.as(name(aggregate.name()));
  }

  private Table<?> joinedRows(SelectedTable table, SelectedTable counted) {
    Table<?> rows = filteredRows(table);
    for (SelectedTable linked : table.linkedTables()) {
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
    for (SelectedField selected : table.fields().values()) {
      if (selected instanceof SelectedDimension dimension && dimension.kind() == ELEMENT) {
        rows = rows.leftJoin(lateral(distinctElements(dimension))).on(trueCondition());
      }
    }
    return rows;
  }

  private Table<?> filteredRows(SelectedTable table) {
    String[] searchTerms = table.isRoot() ? selection.searchTerms() : new String[0];
    if (!table.hasFilter() && searchTerms.length == 0) {
      return tableWithInheritanceJoin(table.metadata()).as(name(table.name()));
    }
    return filters
        .filteredRows((SqlTableMetadata) table.metadata(), "rows", table.filter(), searchTerms)
        .asTable(name(table.name()));
  }

  private static Table<?> distinctElements(SelectedDimension array) {
    return selectDistinct(
            field(UNNEST_0, name(array.table().name(), array.column())).as(name(array.column())))
        .asTable(name(array.alias()));
  }

  private Table<?> listStep(SelectedTable list, SelectedTable counted) {
    ListStep step = new ListStep(list, list.leadsTo(counted) ? counted : null);
    if (!listSteps.containsKey(step)) {
      Select<Record> select = listStepSelect(list, step.counted());
      boolean isFirst = listSteps.keySet().stream().noneMatch(other -> other.list() == list);
      String cteName = isFirst ? list.name() : selection.uniqueTableAlias(list.name());
      listSteps.put(step, name(cteName).as(select));
    }
    Name cteName = listSteps.get(step).getQualifiedName();
    return cteName.last().equals(list.name())
        ? table(cteName)
        : table(cteName).as(name(list.name()));
  }

  private Select<Record> listStepSelect(SelectedTable list, SelectedTable counted) {
    List<SelectedDimension> columns = new ArrayList<>(list.dimensions());
    if (counted != null) {
      columns.addAll(counted.countedColumns());
    }
    Table<?> rows = joinedRows(list, counted);
    if (list.parentLinkColumn().isRefArray()) {
      rows = arrayElements(list).join(rows).on(elementCondition(list));
    }
    List<Field<?>> fields = new ArrayList<>(parentKeyFields(list));
    fields.addAll(dimensionFields(list, columns));
    return selectDistinct(fields).from(rows);
  }

  private List<Field<?>> parentKeyFields(SelectedTable list) {
    if (list.parentLinkColumn().isRefArray()) {
      return columnsOf(elements, list.parent().rowKey());
    }
    Column refBack = list.parentLinkColumn().getRefBackColumn();
    List<Field<?>> result = new ArrayList<>();
    for (SelectedDimension key : list.parent().rowKey()) {
      for (Reference reference : refBack.getReferences()) {
        if (reference.getReferencedColumnName().equals(key.column())) {
          Field<?> column = field(name(list.name(), reference.getColumnName()));
          result.add(elementOf(reference, refBack, column).as(name(key.name())));
        }
      }
    }
    return result;
  }

  private Table<?> arrayElements(SelectedTable list) {
    List<Field<?>> fields = new ArrayList<>();
    for (SelectedDimension key : list.parent().rowKey()) {
      fields.add(field(name(key.column())).as(name(key.name())));
    }
    for (Reference reference : list.parentLinkColumn().getReferences()) {
      Field<?> column = field(name(reference.getColumnName()));
      fields.add(
          elementOf(reference, list.parentLinkColumn(), column)
              .as(name(reference.getReferencedColumnName())));
    }
    return select(fields)
        .from(tableWithInheritanceJoin(list.parentLinkColumn().getTable()))
        .asTable(name(elements));
  }

  private static Field<?> elementOf(Reference reference, Column column, Field<?> field) {
    return column.isRefArray() && !reference.isOverlappingRef() ? field(UNNEST_0, field) : field;
  }

  private Condition elementCondition(SelectedTable list) {
    return and(
        list.parentLinkColumn().getReferences().stream()
            .map(Reference::getReferencedColumnName)
            .map(column -> sameValue(name(list.name(), column), name(elements, column)))
            .toList());
  }

  private static Condition sameParent(SelectedTable list) {
    SelectedTable parent = list.parent();
    return and(
        parent.rowKey().stream()
            .map(key -> sameValue(name(list.name(), key.name()), name(key.alias(), key.column())))
            .toList());
  }

  private static Condition refCondition(SelectedTable linked) {
    return refJoinCondition(
        linked.parentLinkColumn(), linked.parent().name(), linked.name(), UnaryOperator.identity());
  }

  private static Condition sameValue(Name left, Name right) {
    return field(left).eq(field(right));
  }

  private static List<Field<?>> dimensionFields(
      SelectedTable step, List<SelectedDimension> dimensions) {
    List<Field<?>> result = new ArrayList<>();
    dimensions.forEach(d -> result.add(dimensionField(step, d).as(name(d.name()))));
    return result;
  }

  private static Field<?> dimensionField(SelectedTable step, SelectedDimension dimension) {
    SelectedTable list = step.firstListTowards(dimension.table());
    if (list != null) {
      return field(name(list.name(), dimension.name()));
    }
    if (dimension.kind() == HAS && dimension.table().isList()) {
      return inline(true);
    }
    Field<?> column = field(name(dimension.alias(), dimension.column()));
    return dimension.kind() == HAS ? field(column.isNotNull()) : column;
  }

  private static List<Field<?>> columnsOf(String alias, List<SelectedDimension> dimensions) {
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
    for (SelectedTable labelled : root.withLinkedTables()) {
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

  private List<Field<?>> resultFields() {
    List<Field<?>> result = new ArrayList<>(columnsOf(groups, root.dimensions()));
    root.aggregates().forEach(aggregate -> result.add(field(name(groups, aggregate.name()))));
    countedTables.forEach(
        (counted, alias) ->
            counted
                .aggregates()
                .forEach(aggregate -> result.add(sharedAggregate(alias, aggregate))));
    for (SelectedTable table : root.withLinkedTables()) {
      for (SelectedField selected : table.fields().values()) {
        if (selected instanceof SelectedLabel label) {
          result.add(field("to_jsonb({0})", labelField(label)).as(name(label.name())));
        }
      }
    }
    return result;
  }

  private static Field<?> sharedAggregate(String counts, SelectedAggregate aggregate) {
    Field<?> value = field(name(counts, aggregate.name()));
    return (aggregate.isRowCount() ? coalesce(value, inline(0L)) : value)
        .as(name(aggregate.name()));
  }

  private static Field<?> labelField(SelectedLabel label) {
    return field(name(label.table().name(), label.column()));
  }

  private List<SortField<?>> orderFields() {
    List<SortField<?>> result = new ArrayList<>();
    selection.orderBy().forEach((field, order) -> result.add(sorted(orderField(field), order)));
    for (SelectedDimension dimension : root.dimensions()) {
      Order order = dimension.kind() == HAS ? Order.DESC : Order.ASC;
      result.add(sorted(orderField(dimension), order));
    }
    return result;
  }

  private Field<?> orderField(SelectedField selected) {
    return switch (selected) {
      case SelectedDimension dimension -> field(name(groups, dimension.name()));
      case SelectedLabel label -> labelField(label);
      case SelectedAggregate aggregate -> field(name(aggregate.name()));
      default -> throw new IllegalArgumentException("A cube cannot be ordered by " + selected);
    };
  }

  private static SortField<?> sorted(Field<?> field, Order order) {
    return (order == Order.DESC ? field.desc() : field.asc()).nullsLast();
  }
}
