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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;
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
import org.molgenis.emx2.sql.cube.StepField.AggregateColumn;
import org.molgenis.emx2.sql.cube.StepField.HasRowsField;

class CubeSqlBuilder {

  private final CubeSelection selection;
  private final SelectedTable root;
  private final SqlQuery filters;
  private final Name groups;
  private final Name countedRows;
  private final Name elements;
  private final Map<SelectedTable, Name> countedTables = new LinkedHashMap<>();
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
    counts.add(groups.as(rootCountSelect()));
    countedTables.forEach((counted, alias) -> counts.add(alias.as(sharedRowCountSelect(counted))));

    List<CommonTableExpression<?>> steps = new ArrayList<>(listSteps.values());
    steps.addAll(counts);
    SelectQuery<Record> cube =
        jooq.with(steps)
            .select(resultFields())
            .from(labelJoins(countJoins(table(groups))))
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
    List<Field<?>> grouping = new ArrayList<>();
    root.groupingFields().forEach(field -> grouping.add(fieldInStep(root, field)));
    List<Field<?>> fields = new ArrayList<>(aliasedFields(root, root.groupingFields()));
    for (SelectedAggregate aggregate : root.aggregates()) {
      Field<?> column = aggregate.isRowCount() ? null : aggregate.column().sourceField();
      fields.add(aggregateField(aggregate, column));
    }
    return select(fields).from(joinedRows(root, null)).groupBy(grouping);
  }

  private Select<Record> sharedRowCountSelect(SelectedTable counted) {
    List<StepField> columns = new ArrayList<>(root.groupingFields());
    columns.addAll(counted.countedColumns());
    Table<?> rows =
        selectDistinct(aliasedFields(root, columns))
            .from(joinedRows(root, counted))
            .where(fieldInStep(root, counted.rowKey().getFirst()).isNotNull())
            .asTable(countedRows);

    List<Field<?>> grouping = fieldsIn(countedRows, root.groupingFields());
    List<Field<?>> fields = new ArrayList<>(grouping);
    for (SelectedAggregate aggregate : counted.aggregates()) {
      Field<?> column = aggregate.isRowCount() ? null : aggregate.column().fieldIn(countedRows);
      fields.add(aggregateField(aggregate, column));
    }
    return select(fields).from(rows).groupBy(grouping);
  }

  private static Field<?> aggregateField(SelectedAggregate aggregate, @Nullable Field<?> column) {
    Field<?> result =
        switch (aggregate.function()) {
          case COUNT, EXISTS, RANGE -> count();
          case SUM -> field("sum({0})", column);
          case AVG -> field("avg({0})", column);
        };
    return result.as(aggregate.alias());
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
    for (Map.Entry<Name, Field<Object>> array : table.unnestedArrays().entrySet()) {
      Table<?> elementRows = distinctElements(array.getValue()).asTable(array.getKey());
      rows = rows.leftJoin(lateral(elementRows)).on(trueCondition());
    }
    return rows;
  }

  private Table<?> filteredRows(SelectedTable table) {
    String[] searchTerms = table.isRoot() ? selection.searchTerms() : new String[0];
    if (!table.hasFilter() && searchTerms.length == 0) {
      return tableWithInheritanceJoin(table.metadata()).as(table.alias());
    }
    return filters
        .filteredRows((SqlTableMetadata) table.metadata(), "rows", table.filter(), searchTerms)
        .asTable(table.alias());
  }

  private static Select<?> distinctElements(Field<Object> array) {
    return selectDistinct(field(UNNEST_0, array).as(array.getName()));
  }

  private Table<?> listStep(SelectedTable list, SelectedTable counted) {
    ListStep step = new ListStep(list, list.leadsTo(counted) ? counted : null);
    if (!listSteps.containsKey(step)) {
      Select<Record> select = listStepSelect(list, step.counted());
      boolean isFirst = listSteps.keySet().stream().noneMatch(other -> other.list() == list);
      Name cteName = isFirst ? list.alias() : selection.uniqueTableAlias(list.name());
      listSteps.put(step, cteName.as(select));
    }
    Name cteName = listSteps.get(step).getQualifiedName();
    return cteName.equals(list.alias()) ? table(cteName) : table(cteName).as(list.alias());
  }

  private Select<Record> listStepSelect(SelectedTable list, SelectedTable counted) {
    List<StepField> columns = new ArrayList<>(list.groupingFields());
    if (counted != null) {
      columns.addAll(counted.countedColumns());
    }
    Table<?> rows = joinedRows(list, counted);
    if (list.parentLinkColumn().isRefArray()) {
      rows = arrayElements(list).join(rows).on(elementCondition(list));
    }
    List<Field<?>> fields = new ArrayList<>(parentKeyFields(list));
    fields.addAll(aliasedFields(list, columns));
    return selectDistinct(fields).from(rows);
  }

  private List<Field<?>> parentKeyFields(SelectedTable list) {
    if (list.parentLinkColumn().isRefArray()) {
      return fieldsIn(elements, list.parent().rowKey());
    }
    Column refBack = list.parentLinkColumn().getRefBackColumn();
    List<Field<?>> result = new ArrayList<>();
    for (AggregateColumn key : list.parent().rowKey()) {
      for (Reference reference : refBack.getReferences()) {
        if (reference.getReferencedColumnName().equals(key.sourceField().getName())) {
          Field<?> column = list.sourceField(reference.getColumnName());
          result.add(elementOf(reference, refBack, column).as(key.alias()));
        }
      }
    }
    return result;
  }

  private Table<?> arrayElements(SelectedTable list) {
    List<Field<?>> fields = new ArrayList<>();
    for (AggregateColumn key : list.parent().rowKey()) {
      fields.add(field(name(key.sourceField().getName())).as(key.alias()));
    }
    for (Reference reference : list.parentLinkColumn().getReferences()) {
      Field<?> column = field(name(reference.getColumnName()));
      fields.add(
          elementOf(reference, list.parentLinkColumn(), column)
              .as(name(reference.getReferencedColumnName())));
    }
    return select(fields)
        .from(tableWithInheritanceJoin(list.parentLinkColumn().getTable()))
        .asTable(elements);
  }

  private static Field<?> elementOf(Reference reference, Column column, Field<?> field) {
    return column.isRefArray() && !reference.isOverlappingRef() ? field(UNNEST_0, field) : field;
  }

  private Condition elementCondition(SelectedTable list) {
    return and(
        list.parentLinkColumn().getReferences().stream()
            .map(Reference::getReferencedColumnName)
            .map(column -> list.sourceField(column).eq(field(elements.append(column))))
            .toList());
  }

  private static Condition sameParent(SelectedTable list) {
    return and(
        list.parent().rowKey().stream()
            .map(key -> key.fieldIn(list.alias()).eq(key.sourceField()))
            .toList());
  }

  private static Condition refCondition(SelectedTable linked) {
    return refJoinCondition(
        linked.parentLinkColumn(), linked.parent().name(), linked.name(), UnaryOperator.identity());
  }

  private static List<Field<?>> aliasedFields(SelectedTable step, List<StepField> fields) {
    List<Field<?>> result = new ArrayList<>();
    fields.forEach(field -> result.add(fieldInStep(step, field).as(field.alias())));
    return result;
  }

  private static Field<?> fieldInStep(SelectedTable step, StepField field) {
    SelectedTable list = step.firstListTowards(field.table());
    return list == null ? field.sourceField() : field.fieldIn(list.alias());
  }

  private static List<Field<?>> fieldsIn(Name step, List<? extends StepField> fields) {
    List<Field<?>> result = new ArrayList<>();
    fields.forEach(field -> result.add(field.fieldIn(step)));
    return result;
  }

  private Table<?> countJoins(Table<?> answer) {
    Table<?> result = answer;
    for (Name counts : countedTables.values()) {
      result = result.leftJoin(table(counts)).on(sameGroup(counts));
    }
    return result;
  }

  private Condition sameGroup(Name counts) {
    if (!root.hasDimensions()) {
      return trueCondition();
    }
    // records compare nulls as equal and allow a merge join, which "is not distinct from" does not
    return condition(
        "cast(row({0}) as record) = cast(row({1}) as record)",
        list(fieldsIn(groups, root.groupingFields())),
        list(fieldsIn(counts, root.groupingFields())));
  }

  private Table<?> labelJoins(Table<?> answer) {
    Table<?> result = answer;
    for (SelectedTable labelled : root.withLinkedTables()) {
      if (!labelled.groupKey().isEmpty()) {
        List<Condition> sameKey =
            labelled.groupKey().stream()
                .map(key -> key.sourceField().eq(key.fieldIn(groups)))
                .toList();
        Table<?> labels = tableWithInheritanceJoin(labelled.metadata()).as(labelled.alias());
        result = result.leftJoin(labels).on(and(sameKey));
      }
    }
    return result;
  }

  private List<Field<?>> resultFields() {
    List<Field<?>> result = new ArrayList<>(fieldsIn(groups, root.groupingFields()));
    root.aggregates().forEach(aggregate -> result.add(field(groups.append(aggregate.alias()))));
    countedTables.forEach(
        (counted, alias) ->
            counted
                .aggregates()
                .forEach(aggregate -> result.add(sharedAggregate(alias, aggregate))));
    for (SelectedTable table : root.withLinkedTables()) {
      for (SelectedField selected : table.fields().values()) {
        if (selected instanceof SelectedLabel label) {
          result.add(field("to_jsonb({0})", label.sourceField()).as(label.alias()));
        }
      }
    }
    return result;
  }

  private static Field<?> sharedAggregate(Name counts, SelectedAggregate aggregate) {
    Field<?> value = field(counts.append(aggregate.alias()));
    return (aggregate.isRowCount() ? coalesce(value, inline(0L)) : value).as(aggregate.alias());
  }

  private List<SortField<?>> orderFields() {
    List<SortField<?>> result = new ArrayList<>();
    selection.orderBy().forEach((field, order) -> result.add(sorted(orderField(field), order)));
    for (StepField field : root.groupingFields()) {
      Order order = field instanceof HasRowsField ? Order.DESC : Order.ASC;
      result.add(sorted(field.fieldIn(groups), order));
    }
    return result;
  }

  private Field<?> orderField(SelectedField selected) {
    return switch (selected) {
      case SelectedDimension dimension -> dimension.fieldIn(groups);
      case SelectedLabel label -> label.sourceField();
      case SelectedAggregate aggregate -> field(aggregate.alias());
      default -> throw new IllegalArgumentException("A cube cannot be ordered by " + selected);
    };
  }

  private static SortField<?> sorted(Field<?> field, Order order) {
    return (order == Order.DESC ? field.desc() : field.asc()).nullsLast();
  }
}
