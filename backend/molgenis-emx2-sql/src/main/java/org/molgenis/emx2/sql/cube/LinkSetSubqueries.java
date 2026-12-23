package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.list;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectDistinct;
import static org.jooq.impl.DSL.table;
import static org.molgenis.emx2.sql.cube.CubeColumn.columnsToFields;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;

/**
 * Writes the subqueries for the link sets of a list table. A link set is the rows that one value
 * links to, such as the instruments of one variable. Example: 1,000 variables have only 27
 * different link sets, and all variables with the same link set have the same counts.
 */
record LinkSetSubqueries(
    SelectedTable listTable, Name alias, Name setNumber, Name sets, Name links) {

  private static final int MIN_VALUES_PER_SET = 2;

  @Nullable
  static SelectedTable firstListBehindARef(SelectedTable base) {
    return base.withLinkedTables().stream()
        .filter(SelectedTable::isList)
        .filter(table -> !table.parent().isBase() && !table.parent().isList())
        .findFirst()
        .orElse(null);
  }

  Field<Boolean> areShared() {
    return field(
        "count(*) >= {0} * count(distinct {1})",
        Boolean.class, inline(MIN_VALUES_PER_SET), field(links));
  }

  Table<?> linksPerValue() {
    Field<?> linksOfValue =
        field(
            "sum(hashtextextended(cast(row({0}) as text), 0))",
            list(columnsToFields(listTable.alias(), listTable.parent().rowKey())));
    return select(linksOfValue.as(links))
        .from(table(listTable.alias()))
        .groupBy(columnsToFields(listTable.alias(), listTable.groupingColumns()))
        .asTable(sets);
  }

  boolean hasColumn(CubeColumn column) {
    return listTable.isOnPathTo(column.table())
        && !column.equals(listTable.linkedRowExistsColumn());
  }

  CommonTableExpression<?> setsCte() {
    List<Field<?>> dimensions = columnsToFields(listTable.alias(), listTable.groupingColumns());
    List<Field<?>> keys = columnsToFields(listTable.alias(), listTable.parent().rowKey());
    List<Field<?>> fields = new ArrayList<>(dimensions);
    List<Field<?>> linkArrays = new ArrayList<>();
    for (int i = 0; i < keys.size(); i++) {
      Field<?> linkArray = field("array_agg({0} order by {1})", keys.get(i), list(keys));
      linkArrays.add(linkArray);
      fields.add(linkArray.as(listTable.parent().rowKey().get(i).alias()));
    }
    fields.add(field("dense_rank() over (order by {0})", list(linkArrays)).as(setNumber));
    return alias.as(select(fields).from(table(listTable.alias())).groupBy(dimensions));
  }

  Table<?> distinctSets() {
    List<Field<?>> fields = columnsToFields(alias, listTable.parent().rowKey());
    fields.add(field(alias.append(setNumber)));
    return selectDistinct(fields).from(table(alias)).asTable(sets);
  }

  Condition sameSet(Name countedRows) {
    return field(alias.append(setNumber)).eq(field(countedRows.append(setNumber)));
  }

  Table<?> linksOfOneSet() {
    List<CubeColumn> keys = listTable.parent().rowKey();
    List<Field<?>> names = new ArrayList<>();
    keys.forEach(key -> names.add(field(key.alias())));
    Table<?> unnested =
        table("unnest({0}) as {1}({2})", list(columnsToFields(sets, keys)), links, list(names));
    return select(withLinkedRowExists(columnsToFields(links, keys)))
        .from(unnested)
        .asTable(listTable.alias());
  }

  Table<?> linksOfAnySet() {
    return selectDistinct(
            withLinkedRowExists(columnsToFields(listTable.alias(), listTable.parent().rowKey())))
        .from(table(listTable.alias()))
        .asTable(listTable.alias());
  }

  private List<Field<?>> withLinkedRowExists(List<Field<?>> keys) {
    List<Field<?>> fields = new ArrayList<>(keys);
    fields.add(inline(true).as(listTable.linkedRowExistsColumn().alias()));
    return fields;
  }
}
