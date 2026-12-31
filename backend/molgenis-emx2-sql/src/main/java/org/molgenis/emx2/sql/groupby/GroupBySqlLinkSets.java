package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.arrayAgg;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.countDistinct;
import static org.jooq.impl.DSL.denseRank;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.list;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.orderBy;
import static org.jooq.impl.DSL.row;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.selectDistinct;
import static org.jooq.impl.DSL.sum;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.SQLDataType.BIGINT;
import static org.jooq.impl.SQLDataType.CLOB;
import static org.molgenis.emx2.sql.groupby.GroupByColumn.qualifiedFields;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;

/**
 * Writes the subqueries for the link sets of a list table. Example: 1,000 variables have only 27
 * different link sets, and all variables with the same link set have the same counts. The CTE
 * {@code setPerCategory} holds the link set of each category.
 */
record GroupBySqlLinkSets(
    GroupBySelectedTable listTable, Name setPerCategory, Name setNumber, Name sets, Name links) {

  private static final int MIN_CATEGORIES_PER_SET = 2;

  @Nullable
  static GroupBySelectedTable findFirstListBehindRef(GroupBySelectedTable base) {
    return base.withAllLinkedTables().stream()
        .filter(GroupBySelectedTable::isList)
        .filter(table -> !table.parent().isBase() && !table.parent().isList())
        .findFirst()
        .orElse(null);
  }

  Field<Boolean> areSharedField() {
    return field(count().ge(countDistinct(field(links)).mul(inline(MIN_CATEGORIES_PER_SET))));
  }

  Table<?> linksPerCategory() {
    Field<?> linksOfCategory =
        sum(
            function(
                "hashtextextended",
                BIGINT,
                field(row(qualifiedFields(listTable.alias(), listTable.parent().rowKey())))
                    .cast(CLOB),
                inline(0)));
    return select(linksOfCategory.as(links))
        .from(table(listTable.alias()))
        .groupBy(qualifiedFields(listTable.alias(), listTable.groupingColumns()))
        .asTable(sets);
  }

  boolean isCategoryColumn(GroupByColumn column) {
    return listTable.isOnPathTo(column.table())
        && !column.equals(listTable.linkedRowExistsColumn());
  }

  CommonTableExpression<?> createSetsCte() {
    List<Field<?>> dimensions = qualifiedFields(listTable.alias(), listTable.groupingColumns());
    List<Field<?>> keys = qualifiedFields(listTable.alias(), listTable.parent().rowKey());
    List<Field<?>> fields = new ArrayList<>(dimensions);
    List<Field<?>> linkArrays = new ArrayList<>();
    for (int i = 0; i < keys.size(); i++) {
      Field<?> linkArray = arrayAgg(keys.get(i)).orderBy(keys);
      linkArrays.add(linkArray);
      fields.add(linkArray.as(listTable.parent().rowKey().get(i).alias()));
    }
    fields.add(denseRank().over(orderBy(linkArrays)).as(setNumber));
    return setPerCategory.as(select(fields).from(table(listTable.alias())).groupBy(dimensions));
  }

  Table<?> distinctSets() {
    List<Field<?>> fields = qualifiedFields(setPerCategory, listTable.parent().rowKey());
    fields.add(field(name(setPerCategory, setNumber)));
    return selectDistinct(fields).from(table(setPerCategory)).asTable(sets);
  }

  Condition sameSet(Name countedRows) {
    return field(name(setPerCategory, setNumber)).eq(field(name(countedRows, setNumber)));
  }

  Table<?> linksOfOneSet() {
    List<GroupByColumn> keys = listTable.parent().rowKey();
    List<Field<?>> names = new ArrayList<>();
    keys.forEach(key -> names.add(field(key.alias())));
    Table<?> unnested =
        table("unnest({0}) as {1}({2})", list(qualifiedFields(sets, keys)), links, list(names));
    return select(withLinkedRowExists(qualifiedFields(links, keys)))
        .from(unnested)
        .asTable(listTable.alias());
  }

  Table<?> linksOfAnySet() {
    return selectDistinct(
            withLinkedRowExists(qualifiedFields(listTable.alias(), listTable.parent().rowKey())))
        .from(table(listTable.alias()))
        .asTable(listTable.alias());
  }

  private List<Field<?>> withLinkedRowExists(List<Field<?>> keys) {
    List<Field<?>> fields = new ArrayList<>(keys);
    fields.add(inline(true).as(listTable.linkedRowExistsColumn().alias()));
    return fields;
  }
}
