package org.molgenis.emx2;

import static org.molgenis.emx2.Operator.AND;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SelectColumn {
  private String column;
  private String alias;
  private Map<String, SelectColumn> children = new LinkedHashMap<>();
  private int limit = 0;
  private int offset = 0;
  private Filter filter;
  private Integer level;
  private List<SelectPath> paths = List.of();
  private boolean needsEveryPath = false;
  private boolean includingParents = false;
  private List<SelectGroup> groups = List.of();
  private String other;
  private String[] breaks;
  private Map<String, Order> orderBy = new LinkedHashMap<>();

  public SelectColumn(String column) {
    this.column = column;
    this.filter = new FilterBean(AND);
  }

  public SelectColumn(String column, String... subselects) {
    this(column);
    for (String subName : subselects) {
      children.put(subName, new SelectColumn(subName));
    }
  }

  public SelectColumn(String column, SelectColumn... subselects) {
    this(column);
    for (SelectColumn s : subselects) {
      this.children.put(s.getResultKey(), s);
    }
  }

  public SelectColumn(String column, Collection<String> subselects) {
    this(column);
    this.select(subselects);
  }

  public static SelectColumn s(String column) {
    return new SelectColumn(column);
  }

  public static SelectColumn s(String column, SelectColumn... sub) {
    return new SelectColumn(column, sub);
  }

  public String getColumn() {
    return column;
  }

  /** Names this selection in the result when one column is selected more than once. */
  public SelectColumn as(String alias) {
    this.alias = alias;
    return this;
  }

  /** Rolls an ontology term of a cube up to its ancestor at this depth, the top being 1. */
  public SelectColumn level(Integer level) {
    this.level = level;
    return this;
  }

  public Integer getLevel() {
    return level;
  }

  /** For {@code _by} in a cube: groups by the values that any of these paths reaches. */
  public SelectColumn paths(SelectPath... paths) {
    this.paths = List.of(paths);
    return this;
  }

  public List<SelectPath> getPaths() {
    return paths;
  }

  /** Groups a row only by the values that all paths reach. */
  public SelectColumn needsEveryPath(boolean needsEveryPath) {
    this.needsEveryPath = needsEveryPath;
    return this;
  }

  public boolean needsEveryPath() {
    return needsEveryPath;
  }

  /** For {@code _by} in a cube: an ontology term counts also under each of its parents. */
  public SelectColumn includingParents(boolean includingParents) {
    this.includingParents = includingParents;
    return this;
  }

  public boolean isIncludingParents() {
    return includingParents;
  }

  /** For {@code _by} in a cube: merges values into groups with a name. */
  public SelectColumn groups(SelectGroup... groups) {
    this.groups = List.of(groups);
    return this;
  }

  public List<SelectGroup> getGroups() {
    return groups;
  }

  /** The name of one group for all values that no group holds. */
  public SelectColumn other(String other) {
    this.other = other;
    return this;
  }

  public String getOther() {
    return other;
  }

  /** For {@code _by} in a cube: bins of the query, in place of those of the model. */
  public SelectColumn breaks(String... breaks) {
    this.breaks = breaks;
    return this;
  }

  public String[] getBreaks() {
    return breaks;
  }

  public String getAlias() {
    return alias;
  }

  public String getResultKey() {
    return alias == null ? column : alias;
  }

  public boolean has(String name) {
    return children.containsKey(name);
  }

  public SelectColumn getSubselect(String name) {
    return children.get(name);
  }

  public Collection<SelectColumn> getSubselect() {
    return children.values();
  }

  public Collection<String> getColumnNames() {
    return children.keySet();
  }

  public void setLimit(int limit) {
    this.limit = limit;
  }

  public void setOffset(int offset) {
    this.offset = offset;
  }

  public int getLimit() {
    return limit;
  }

  public int getOffset() {
    return offset;
  }

  public void setOrderBy(Map<String, Order> values) {
    this.orderBy.putAll(values);
  }

  public Map<String, Order> getOrderBy() {
    return orderBy;
  }

  public SelectColumn subselect(SelectColumn... selects) {
    for (SelectColumn select : selects) {
      this.children.put(select.getResultKey(), select);
    }
    return this;
  }

  public SelectColumn select(String... columnName) {
    for (String name : columnName) {
      this.children.put(name, s(name));
    }
    return this;
  }

  public SelectColumn select(Collection<String> columnName) {
    return this.select(columnName.toArray(new String[0]));
  }

  public SelectColumn where(Filter... filters) {
    this.filter.addSubfilters(filters);
    return this;
  }

  public Filter getFilter() {
    return filter;
  }
}
