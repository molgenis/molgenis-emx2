package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.and;
import static org.jooq.impl.DSL.count;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.lateral;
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
import java.util.List;
import java.util.function.UnaryOperator;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.SelectQuery;
import org.jooq.SortField;
import org.jooq.Table;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.molgenis.emx2.sql.cube.CubeField.Dimension;
import org.molgenis.emx2.sql.cube.CubeField.Label;
import org.molgenis.emx2.sql.cube.CubeField.Measure;

/**
 * Writes a cube as one SQL statement. It counts the roots per group, and joins the labels to the
 * finished groups.
 */
class CubeSqlBuilder {

  private final CubeSelection selection;
  private final CubeTable root;
  private final SqlQuery filters;
  private final String groups;

  /**
   * @param filters writes every filter and search
   */
  CubeSqlBuilder(CubeSelection selection, SqlQuery filters) {
    this.selection = selection;
    this.root = selection.root();
    this.filters = filters;
    this.groups = selection.uniqueAlias("groups");
  }

  Select<Record> cubeSelect(DSLContext jooq) {
    SelectQuery<Record> cube =
        jooq.with(name(groups).as(rootCountSelect()))
            .select(answerFields())
            .from(labelJoins(table(name(groups))))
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

  /** Counts the roots per group. The joined rows hold each root once per group. */
  private Select<Record> rootCountSelect() {
    List<Field<?>> dimensions = new ArrayList<>();
    List<Field<?>> fields = new ArrayList<>();
    for (Dimension dimension : root.dimensions()) {
      dimensions.add(dimensionField(dimension));
      fields.add(dimensionField(dimension).as(name(dimension.name())));
    }
    for (Measure measure : root.measures()) {
      fields.add(measureField(measure, name(root.name(), measure.column())));
    }
    return select(fields).from(joinedRows(root)).groupBy(dimensions);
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
  private Table<?> joinedRows(CubeTable table) {
    Table<?> rows = filteredRows(table);
    for (CubeTable linked : table.links()) {
      if (linked.isRequired()) {
        rows = rows.join(joinedRows(linked)).on(refCondition(linked));
      } else {
        rows = rows.leftJoin(joinedRows(linked)).on(refCondition(linked));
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

  private static Condition refCondition(CubeTable linked) {
    return refJoinCondition(
        linked.link(), linked.parent().name(), linked.name(), UnaryOperator.identity());
  }

  private static Condition sameValue(Name left, Name right) {
    return field(left).eq(field(right));
  }

  private static Field<?> dimensionField(Dimension dimension) {
    Field<?> column = field(name(dimension.alias(), dimension.column()));
    return dimension.kind() == HAS ? field(column.isNotNull()) : column;
  }

  private static List<Field<?>> columnsOf(String alias, List<Dimension> dimensions) {
    List<Field<?>> result = new ArrayList<>();
    dimensions.forEach(dimension -> result.add(field(name(alias, dimension.name()))));
    return result;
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
    for (CubeTable table : root.withLinkedTables()) {
      for (CubeField selected : table.fields().values()) {
        if (selected instanceof Label label) {
          result.add(field("to_jsonb({0})", labelField(label)).as(name(label.name())));
        }
      }
    }
    return result;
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
