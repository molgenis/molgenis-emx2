package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.selectDistinct;
import static org.jooq.impl.DSL.when;
import static org.molgenis.emx2.sql.SqlQuery.UNNEST_0;
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.AVG;
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.COUNT;
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.EXISTS;
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.MAX;
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.MIN;
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.RANGE;
import static org.molgenis.emx2.sql.cube.CubeAggregateFunction.SUM;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkBreaksPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkFilterPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkSearchPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkSelectPermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkUsePermitted;
import static org.molgenis.emx2.sql.cube.CubePermissions.checkViewPermitted;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Order;
import org.molgenis.emx2.Query;
import org.molgenis.emx2.SelectColumn;
import org.molgenis.emx2.SelectPath;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.TableType;

class CubeSelection {

  private static final String BY = "_by";
  private static final String FACET_OPTION = "option";
  private static final String FACET_COUNT = "_count";
  static final String FACET_COUNT_ANSWER = "count";

  private final CubeAliases aliases = new CubeAliases();
  private final CubeSelectedTable base;
  private final Query query;
  private final Map<CubeSelected, Order> orderBy = new LinkedHashMap<>();
  private final boolean isFacet;

  CubeSelection(TableMetadata table, Query query) {
    this.query = requireNonNull(query);
    this.isFacet = false;
    checkSearchTermsPermitted(table);
    this.base = createSelectedTable(null, null, table, query.getSelect(), query.getFilter());
    base.withAllLinkedTables().forEach(this::applyRoles);
    query.getOrderBy().forEach((path, order) -> orderBy.put(getOrderField(path), order));
  }

  /** A facet: the rows of the table per option that any of the paths reaches. */
  CubeSelection(TableMetadata table, Query query, List<SelectPath> paths) {
    this.query = requireNonNull(query);
    this.isFacet = true;
    checkSearchTermsPermitted(table);
    if (paths.isEmpty()) {
      throw new MolgenisException("A facet needs at least one path");
    }
    this.base = createTable(table.getTableName(), null, null, table, query.getFilter(), false);
    SelectColumn option =
        new SelectColumn(BY).as(FACET_OPTION).paths(paths.toArray(SelectPath[]::new));
    base.addField(FACET_OPTION, createPathDimension(base, option));
    // a selected count is added also without the role for it, so that the role check refuses it
    if (query.getSelect().has(FACET_COUNT_ANSWER)
        || usedTables(base).stream().allMatch(CubePermissions::canCount)) {
      base.addField(FACET_COUNT, base.rowCount(COUNT));
    }
    applyRoles(base);
  }

  boolean isFacet() {
    return isFacet;
  }

  private void checkSearchTermsPermitted(TableMetadata table) {
    if (query.getSearchTerms().length > 0) {
      checkSearchPermitted(table);
    }
  }

  /**
   * The weakest role on the tables that a count depends on decides how the user sees it: the tables
   * on the path to the count, and all tables that form groups.
   */
  private void applyRoles(CubeSelectedTable table) {
    Set<TableMetadata> usedTables = usedTables(table);
    if (table.hasRowCount()) {
      usedTables.forEach(CubePermissions::checkCountPermitted);
    }
    if (table.hasNumbers()) {
      checkNumbersPermitted(table, usedTables);
    }
    if (usedTables.stream().anyMatch(CubePermissions::hasRoundedCounts)) {
      table.roundRowCounts();
    }
  }

  private Set<TableMetadata> usedTables(CubeSelectedTable table) {
    Set<TableMetadata> result = new LinkedHashSet<>();
    for (CubeSelectedTable used : base.withAllReadTables()) {
      if (used.isOnPathTo(table) || used.hasDimensions()) {
        result.addAll(used.usedTables());
      }
    }
    return result;
  }

  /** An exact sum per group of a table with rounded counts would give those counts away. */
  private void checkNumbersPermitted(CubeSelectedTable table, Set<TableMetadata> usedTables) {
    for (CubeSelectedTable linked = table;
        !linked.isBase() && !linked.parent().isBase();
        linked = linked.parent()) {
      checkViewPermitted(linked.parent().metadata(), linked.parentLinkColumn());
    }
    usedTables.forEach(CubePermissions::checkExactCountPermitted);
  }

  CubeSelectedTable base() {
    return base;
  }

  String[] searchTerms() {
    return query.getSearchTerms();
  }

  Map<CubeSelected, Order> orderBy() {
    return orderBy;
  }

  int limit() {
    return query.getSelect().getLimit();
  }

  int offset() {
    return query.getSelect().getOffset();
  }

  CubeAliases aliases() {
    return aliases;
  }

  private CubeSelectedTable createSelectedTable(
      CubeSelectedTable parent,
      Column parentLinkColumn,
      TableMetadata metadata,
      SelectColumn select,
      Filter filter) {
    CubeSelectedTable table =
        createTable(
            makePathName(parent, metadata, select),
            parent,
            parentLinkColumn,
            metadata,
            filter,
            selectsOnlyLabelsAndAggregates(metadata, select));
    if (select.getSubselect().isEmpty()) {
      throw new MolgenisException(
          "Select at least one field of '" + select.getResultKey() + "' in the cube");
    }
    for (SelectColumn field : select.getSubselect()) {
      table.addField(getFieldName(metadata, field), createSelectedField(table, field));
    }
    if (select.getLevel() != null) {
      checkSelectsNoDimension(table);
      setLevel(table, select.getLevel());
    }
    if (table.fields().values().stream().anyMatch(CubeSelectedLabel.class::isInstance)) {
      groupByPrimaryKey(table);
    }
    return table;
  }

  private CubeSelectedTable createTable(
      String name,
      @Nullable CubeSelectedTable parent,
      @Nullable Column parentLinkColumn,
      TableMetadata metadata,
      Filter filter,
      boolean groupsOnlyByKey) {
    checkUsePermitted(metadata);
    checkHasPrimaryKey(metadata);
    checkFilterPermitted(metadata, filter);
    Name alias = aliases.makeTableAlias(name);
    CubeSqlUnnestedArray unnestedArray =
        groupsOnlyByKey && canUnnestWithoutCte(parent, parentLinkColumn, filter)
            ? new CubeSqlUnnestedArray(
                parent.sourceField(parentLinkColumn.getReferences().getFirst().getColumnName()),
                aliases.makeTableAlias(alias.last() + "_elements"))
            : null;
    return new CubeSelectedTable(
        alias, parent, parentLinkColumn, unnestedArray, metadata, filter, aliases);
  }

  private void setLevel(CubeSelectedTable table, int level) {
    Name ancestors = aliases.makeTableAlias(table.name() + "_ancestors");
    table.setLevel(new CubeOntologyLevel(ancestors, table.metadata(), level));
  }

  /**
   * An array of refs needs no CTE when each element that the user sees gives its own group: labels
   * group by the key of the linked row. A hidden or filtered element would give an empty group.
   */
  private static boolean canUnnestWithoutCte(
      @Nullable CubeSelectedTable parent, @Nullable Column link, Filter filter) {
    return parent != null
        && link != null
        && link.isRefArray()
        && link.getReferences().size() == 1
        && filter.getSubfilters().isEmpty()
        && (parent.isBase() || parent.isList())
        && !CubePermissions.isRowLevelRestricted(link.getRefTable());
  }

  private static boolean selectsOnlyLabelsAndAggregates(TableMetadata table, SelectColumn select) {
    return select.getLevel() == null
        && select.getSubselect().stream().allMatch(field -> isLabelOrAggregate(table, field));
  }

  private static boolean isLabelOrAggregate(TableMetadata table, SelectColumn field) {
    Column column = table.getColumnByNameIncludingSubclasses(field.getColumn());
    return column == null
        ? !BY.equals(field.getColumn())
        : CubeFieldType.of(table, false, column) == CubeFieldType.LABEL;
  }

  private static String makePathName(
      CubeSelectedTable parent, TableMetadata metadata, SelectColumn select) {
    if (parent == null) {
      return metadata.getTableName();
    }
    return parent.isBase() ? select.getResultKey() : parent.name() + "_" + select.getResultKey();
  }

  private static String getFieldName(TableMetadata table, SelectColumn select) {
    if (select.getAlias() != null) {
      return select.getAlias();
    }
    Column column = table.getColumnByNameIncludingSubclasses(select.getColumn());
    return column == null ? select.getColumn() : column.getIdentifier();
  }

  private void groupByPrimaryKey(CubeSelectedTable table) {
    List<Field<?>> keys = table.metadata().getPrimaryKeyFields();
    for (Field<?> key : keys) {
      String link = table.parentLinkColumn().getName();
      String name = keys.size() == 1 ? link : link + "." + key.getName();
      Field<Object> value = table.sourceField(key.getName());
      if (table.level() != null) {
        value = table.level().ancestorOf(value);
      }
      table.addLabelKey(new CubeColumn(aliases.makeColumnAlias(name), table, value));
    }
  }

  private CubeSelected createSelectedField(CubeSelectedTable table, SelectColumn select) {
    return switch (select.getColumn()) {
      case "_exists" -> table.rowCount(EXISTS);
      case "_count" -> table.rowCount(COUNT);
      case "_range" -> table.rowCount(RANGE);
      case "_sum" -> createSelectedColumnAggregate(table, SUM, select);
      case "_avg" -> createSelectedColumnAggregate(table, AVG, select);
      case "_min" -> createSelectedColumnAggregate(table, MIN, select);
      case "_max" -> createSelectedColumnAggregate(table, MAX, select);
      case BY -> createPathDimension(table, select);
      default -> createSelectedColumn(table, select);
    };
  }

  private CubeSelectedColumnAggregate createSelectedColumnAggregate(
      CubeSelectedTable table, CubeAggregateFunction function, SelectColumn select) {
    Map<String, CubeSelectedAggregate> result = new LinkedHashMap<>();
    for (SelectColumn selected : select.getSubselect()) {
      Column column = getColumn(table.metadata(), selected.getColumn());
      checkViewPermitted(table.metadata(), column);
      if (!column.getColumnType().isNumericType()) {
        throw new MolgenisException(
            describe(column)
                + " is not a number, so a cube has no %s of it".formatted(select.getColumn()));
      }
      CubeColumn number = table.findOrAddNumberColumn(column.getName());
      Name alias =
          aliases.makeColumnAlias(number.alias().last() + "_" + function.name().toLowerCase());
      result.put(
          getFieldName(table.metadata(), selected),
          new CubeSelectedAggregate(alias, function, number, alias));
    }
    return new CubeSelectedColumnAggregate(result);
  }

  private CubeSelected createSelectedColumn(CubeSelectedTable table, SelectColumn select) {
    Column column = getColumn(table.metadata(), select.getColumn());
    if (select.getLevel() != null) {
      checkLevel(column, select.getLevel());
    }
    CubeFieldType type = CubeFieldType.of(table.metadata(), table.isBase(), column);
    if (type != CubeFieldType.NONE) {
      checkSelectPermitted(table.metadata(), table.isBase(), column);
    }
    return switch (type) {
      case LINK ->
          createSelectedTable(table, column, column.getRefTable(), select, select.getFilter());
      case VALUE, BIN -> createSelectedDimension(table, column);
      case LABEL -> createSelectedLabel(table, column);
      case NONE -> throw new MolgenisException(refusalAsDimension(column));
    };
  }

  private static String refusalAsDimension(Column column) {
    return describe(column) + " cannot be a dimension" + adviceForDimension(column);
  }

  private static String adviceForDimension(Column column) {
    if (column.getColumnType().isStringyType()) {
      return ". Use an ontology or an enum";
    }
    boolean canHaveGroupBreaks =
        column.getColumnType().isNumericType() || CubeGroupBreaks.isPeriod(column.getColumnType());
    return canHaveGroupBreaks ? " without 'groupBreaks'" : "";
  }

  private CubeSelectedLabel createSelectedLabel(CubeSelectedTable table, Column column) {
    return new CubeSelectedLabel(
        new CubeColumn(
            aliases.makeColumnAlias(column.getName()), table, table.sourceField(column.getName())));
  }

  private CubeSelectedDimension createSelectedDimension(CubeSelectedTable table, Column column) {
    return createSelectedDimension(table, column, findBreaks(column, null));
  }

  private CubeSelectedDimension createSelectedDimension(
      CubeSelectedTable table, Column column, @Nullable CubeGroupBreaks breaks) {
    boolean isArray = column.getColumnType().isArray();
    Field<Object> value = table.sourceField(column.getName());
    if (isArray) {
      value = field(UNNEST_0, Object.class, value);
    }
    if (breaks != null) {
      value = breaks.binNumber(value).coerce(Object.class);
    }
    Table<?> elements = null;
    if (isArray) {
      Name elementsAlias = aliases.makeTableAlias(table.name() + "_" + column.getName());
      elements = selectDistinct(value.as(column.getName())).asTable(elementsAlias);
      value = field(elementsAlias.append(column.getName()));
    }
    return new CubeSelectedDimension(
        new CubeColumn(aliases.makeColumnAlias(column.getName()), table, value),
        column.getName(),
        breaks,
        elements);
  }

  private CubeSelectedPathDimension createPathDimension(
      CubeSelectedTable table, SelectColumn select) {
    if (select.getPaths().isEmpty()) {
      throw new MolgenisException("'_by' needs at least one path");
    }
    String name = makePathName(table, table.metadata(), select);
    List<CubePath> paths =
        select.getPaths().stream().map(path -> CubePath.of(table.metadata(), path.path())).toList();
    if (isFacet) {
      paths.forEach(CubeSelection::checkCanBeFacet);
    }
    paths.forEach(path -> checkSameEnd(paths.getFirst(), path, select.getBreaks() == null));
    if (isFacet) {
      paths.forEach(path -> checkSameKindOfOption(paths.getFirst(), path));
    }
    List<CubeSelectedPath> selected = new ArrayList<>();
    for (int i = 0; i < paths.size(); i++) {
      Filter filter = select.getPaths().get(i).filter();
      selected.add(createSelectedPath(table, name, paths.get(i), filter, select));
    }
    Column end = paths.getFirst().end();
    CubeGroupBreaks breaks = end.isReference() ? null : findBreaks(end, select.getBreaks());
    CubeNamedGroups groups = createNamedGroups(select, end, breaks);
    CubeTermAncestors ancestors = isFacet && end.isOntology() ? createAncestors(name, end) : null;
    Name pairs = null;
    List<CubeColumn> columns = selected.getFirst().values();
    if (selected.size() > 1 || !selected.getFirst().hasOneValuePerRow() || ancestors != null) {
      pairs = aliases.makeTableAlias(name);
      columns = createPairColumns(table, name, pairs, columns.size(), groups);
    } else if (groups != null) {
      columns = createGroupColumns(name, columns, groups);
    }
    CubeSelectedPathDimension.Label label =
        end.isReference() ? createLabelOfPathEnd(name, end.getRefTable()) : null;
    return new CubeSelectedPathDimension(
        pairs,
        groups,
        columns,
        selected,
        select.needsEveryPath(),
        breaks,
        groups != null && groups.collectsOtherValues() ? null : label,
        ancestors);
  }

  private static void checkCanBeFacet(CubePath path) {
    Column end = path.end();
    if (end.isReference()) {
      if (end.getRefTable().getPrimaryKeyFields().size() > 1) {
        throw new MolgenisException(
            "%s: a facet cannot count table '%s', because it has a key of several columns"
                .formatted(path, end.getRefTableName()));
      }
    } else if (!CubePermissions.isEnumOrBoolean(end) && !CubeGroupBreaks.hasBreaks(end)) {
      throw new MolgenisException(
          "%s: %s cannot be a facet. A facet takes a link, an enum, a boolean, a date, or a number or period with 'groupBreaks'"
              .formatted(path, describe(end)));
    }
  }

  /** A term counts for its ancestors and a plain link does not, so no one filter fits both. */
  private static void checkSameKindOfOption(CubePath first, CubePath other) {
    if (first.end().isOntology() != other.end().isOntology()) {
      throw new MolgenisException(
          "Paths '%s' and '%s' of one facet cannot go together: one is an ontology column and the other a plain link to the same table"
              .formatted(first, other));
    }
  }

  private CubeTermAncestors createAncestors(String name, Column end) {
    return new CubeTermAncestors(
        aliases.makeTableAlias(name + "_ancestors"),
        end.getRefTable(),
        aliases.makeColumnAlias(name + "_parent"),
        aliases.makeColumnAlias(name + "_definition"));
  }

  @Nullable
  private static CubeGroupBreaks findBreaks(Column column, @Nullable String[] breaks) {
    if (breaks != null) {
      return CubeGroupBreaks.of("breaks", breaks, column.getColumnType());
    }
    return CubeGroupBreaks.hasBreaks(column) ? CubeGroupBreaks.of(column) : null;
  }

  @Nullable
  private static CubeNamedGroups createNamedGroups(
      SelectColumn select, Column end, @Nullable CubeGroupBreaks breaks) {
    if (select.getGroups().isEmpty() && select.getOther() == null) {
      return null;
    }
    return new CubeNamedGroups(
        select.getGroups(),
        select.getOther(),
        value -> breaks == null ? value : String.valueOf(getBinNumber(end, breaks, value)));
  }

  private static int getBinNumber(Column column, CubeGroupBreaks breaks, String name) {
    CubeBin bin = CubeBin.of(column, name);
    Integer result = breaks.findBinNumber(bin.lowerBound(), bin.upperBound());
    if (result == null) {
      throw new MolgenisException(
          "'%s' in 'groups' is not one of the bins of column '%s'"
              .formatted(name, column.getName()));
    }
    return result;
  }

  /** For one path with one value per row, where each row itself tells its group. */
  private List<CubeColumn> createGroupColumns(
      String name, List<CubeColumn> values, CubeNamedGroups groups) {
    List<Field<Object>> fields = values.stream().map(CubeColumn::sourceField).toList();
    Field<Integer> number = groups.numberOf(fields);
    if (groups.collectsOtherValues()) {
      number = coalesce(number, when(fields.getFirst().isNotNull(), groups.numberOfOther()));
    }
    number = groups.orNumberWithoutValue(number, fields.getFirst().isNull());
    CubeSelectedTable end = values.getFirst().table();
    List<CubeColumn> result = new ArrayList<>();
    result.add(createColumn(name, end, number));
    if (!groups.collectsOtherValues()) {
      groups.partsOutsideGroups(fields).forEach(part -> result.add(createColumn(name, end, part)));
    }
    return result;
  }

  private CubeColumn createColumn(String name, CubeSelectedTable table, Field<?> field) {
    return new CubeColumn(aliases.makeColumnAlias(name), table, field.coerce(Object.class));
  }

  private List<CubeColumn> createPairColumns(
      CubeSelectedTable table,
      String name,
      Name pairs,
      int size,
      @Nullable CubeNamedGroups groups) {
    List<CubeColumn> values = new ArrayList<>();
    if (groups == null || !groups.collectsOtherValues()) {
      for (int i = 0; i < size; i++) {
        Name alias = aliases.makeColumnAlias(name);
        values.add(new CubeColumn(alias, table, field(pairs.append(alias))));
      }
    }
    if (groups == null) {
      return values;
    }
    Name alias = aliases.makeColumnAlias(name + "_group");
    Field<Integer> number = field(pairs.append(alias), Integer.class);
    Condition hasNoValue =
        values.isEmpty() ? noCondition() : values.getFirst().sourceField().isNull();
    number = groups.orNumberWithoutValue(number, number.isNull().and(hasNoValue));
    List<CubeColumn> result = new ArrayList<>();
    result.add(new CubeColumn(alias, table, number.coerce(Object.class)));
    result.addAll(values);
    return result;
  }

  private CubeSelectedPath createSelectedPath(
      CubeSelectedTable table, String name, CubePath path, Filter filter, SelectColumn select) {
    Column end = path.end();
    Integer level = select.getLevel();
    if (level != null) {
      checkLevel(end, level);
    }
    List<Filter> filters = CubePathFilter.split(path, filter);
    if (isFacet) {
      addTopFilterAlongPath(path, filters);
    }
    CubeSelectedTable first = null;
    CubeSelectedTable last = table;
    String tableName = name;
    for (int i = 0; i < filters.size(); i++) {
      Column link = path.links().get(i);
      checkSelectPermitted(last.metadata(), last.isBase(), link);
      tableName = tableName + "_" + link.getName();
      boolean groupsOnlyByKey = link == end && level == null;
      CubeSelectedTable next =
          createTable(tableName, last, link, link.getRefTable(), filters.get(i), groupsOnlyByKey);
      if (first == null) {
        first = next;
      } else {
        last.addField(link.getIdentifier(), next);
      }
      last = next;
    }
    if (end.isReference()) {
      if (select.getBreaks() != null) {
        throw new MolgenisException(
            path + ": 'breaks' needs a column with a number, a date or a period");
      }
      if (level != null) {
        setLevel(last, level);
      }
      groupByPrimaryKey(last);
      return new CubeSelectedPath(first, null, last.labelKey());
    }
    CubeSelectedDimension dimension = createDimensionAtPathEnd(last, path, select.getBreaks());
    if (first == null) {
      return new CubeSelectedPath(null, dimension, List.of(dimension.column()));
    }
    last.addField(end.getIdentifier(), dimension);
    return new CubeSelectedPath(first, null, List.of(dimension.column()));
  }

  /**
   * The nested conditions of the top filter hold for each linked row on the path to the option, and
   * for the option itself when it is a linked row. They stay in the top filter too, where they
   * select the rows of the table. Not for an ontology column at the end, because a term also counts
   * for its ancestors, which the condition can leave out.
   */
  private void addTopFilterAlongPath(CubePath path, List<Filter> filterPerLink) {
    Collection<Filter> parts = query.getFilter().getSubfilters();
    int links = path.end().isOntology() ? path.links().size() - 1 : path.links().size();
    for (int i = 0; i < links; i++) {
      String link = path.links().get(i).getName();
      List<Filter> nested =
          parts.stream()
              .filter(part -> part.getOperator() == null && link.equals(part.getColumn()))
              .flatMap(part -> part.getSubfilters().stream())
              .toList();
      filterPerLink.get(i).addSubfilters(nested.toArray(Filter[]::new));
      parts = nested;
    }
  }

  private CubeSelectedDimension createDimensionAtPathEnd(
      CubeSelectedTable table, CubePath path, @Nullable String[] ownBreaks) {
    Column column = path.end();
    if (ownBreaks != null) {
      CubeGroupBreaks breaks = findBreaks(column, ownBreaks);
      checkBreaksPermitted(table.metadata(), table.isBase(), column, breaks);
      return createSelectedDimension(table, column, breaks);
    }
    CubeFieldType type = CubeFieldType.of(table.metadata(), table.isBase(), column);
    if (type != CubeFieldType.VALUE && type != CubeFieldType.BIN) {
      throw new MolgenisException(path + ": " + refusalAsDimension(column));
    }
    checkSelectPermitted(table.metadata(), table.isBase(), column);
    return createSelectedDimension(table, column);
  }

  /** The label of an ontology term, or else the name of the row. */
  private CubeSelectedPathDimension.Label createLabelOfPathEnd(String name, TableMetadata table) {
    List<Column> keys = table.getPrimaryKeyColumns();
    keys.forEach(key -> checkViewPermitted(table, key));
    keys.stream().filter(Column::isReference).forEach(CubePermissions::checkViewLinkPermitted);
    boolean isOntology = table.getTableType() == TableType.ONTOLOGIES;
    Column label = table.getColumn(isOntology ? "label" : "name");
    if (label == null || !label.getColumnType().isStringyType() || keys.equals(List.of(label))) {
      return null;
    }
    checkViewPermitted(table, label);
    return new CubeSelectedPathDimension.Label(
        table,
        aliases.makeTableAlias(name + "_labels"),
        label.getName(),
        aliases.makeColumnAlias(name + "_label"));
  }

  private static void checkSameEnd(CubePath first, CubePath other, boolean usesGroupBreaks) {
    Column end = first.end();
    Column otherEnd = other.end();
    boolean isSame =
        end.isReference() && otherEnd.isReference()
            ? isSameTable(end.getRefTable(), otherEnd.getRefTable())
            : typeOfElement(end).equals(typeOfElement(otherEnd));
    if (!isSame) {
      throw new MolgenisException(
          "Paths '%s' and '%s' of one '_by' or facet must end at the same table, or at columns of the same type"
              .formatted(first, other));
    }
    if (usesGroupBreaks && !Arrays.equals(end.getGroupBreaks(), otherEnd.getGroupBreaks())) {
      throw new MolgenisException(
          "Paths '%s' and '%s' of one '_by' or facet must end at columns with the same 'groupBreaks'"
              .formatted(first, other));
    }
  }

  private static boolean isSameTable(TableMetadata table, TableMetadata other) {
    return table.getTableName().equals(other.getTableName())
        && table.getSchemaName().equals(other.getSchemaName());
  }

  private static String typeOfElement(Column column) {
    return column.getColumnType().getBaseType().name().replace("_ARRAY", "");
  }

  private static void checkLevel(Column column, int level) {
    if (!column.isOntology()) {
      throw new MolgenisException("'level' needs an ontology. " + describe(column) + " is not one");
    }
    if (level < 1) {
      throw new MolgenisException("'level' must be 1 or higher, not " + level);
    }
    if (column.getRefTable().getColumn(CubeOntologyLevel.PARENT) == null) {
      throw new MolgenisException(
          "'level' needs table '" + column.getRefTableName() + "' to have a parent column");
    }
  }

  private static void checkSelectsNoDimension(CubeSelectedTable table) {
    for (CubeSelected field : table.fields().values()) {
      if (field instanceof CubeSelectedDimension
          || field instanceof CubeSelectedPathDimension
          || field instanceof CubeSelectedTable) {
        throw new MolgenisException(
            "With 'level', select only labels and aggregates of '" + table.name() + "'");
      }
    }
  }

  private static String describe(Column column) {
    return "Column '" + column.getName() + "' of table '" + column.getTableName() + "'";
  }

  @Nullable
  private CubeSelected findFieldAt(String path) {
    CubeSelected field = base;
    for (String fieldName : path.split("\\.")) {
      field = field instanceof CubeSelectedTable table ? table.fields().get(fieldName) : null;
    }
    return field;
  }

  private CubeSelected getOrderField(String path) {
    CubeSelected field = findFieldAt(path);
    if (field instanceof CubeSelectedPathDimension) {
      throw new MolgenisException(
          "orderby cannot sort '" + path + "', because a '_by' has a fixed order");
    }
    if (field == null
        || field instanceof CubeSelectedTable
        || field instanceof CubeSelectedColumnAggregate) {
      throw new MolgenisException(
          "orderby '" + path + "' is not a count, dimension or label that the cube selects");
    }
    return field;
  }

  private static Column getColumn(TableMetadata table, String name) {
    Column column = table.getColumnByNameIncludingSubclasses(name);
    if (column == null) {
      throw new MolgenisException(
          "Column '" + name + "' is unknown in table '" + table.getTableName() + "'");
    }
    return column;
  }

  private static void checkHasPrimaryKey(TableMetadata table) {
    if (table.getPrimaryKeyFields().isEmpty()) {
      throw new MolgenisException(
          "A cube needs a primary key on table '" + table.getTableName() + "'");
    }
  }
}
