package org.molgenis.emx2.sql;

import java.util.Set;
import org.molgenis.emx2.Column;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.Filter;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Operator;
import org.molgenis.emx2.TableMetadata;

/**
 * Refuses a cube filter that reads row identity. On a table where the user is below Viewer, a
 * filter may only name what may be a dimension at that level: an ontology, an enum or boolean, and
 * a range on a binned column. A filter through a link follows the level of each table it passes.
 */
final class SqlCubeFilterGuard {
  private static final Set<Operator> RANGES = Set.of(Operator.BETWEEN, Operator.NOT_BETWEEN);

  private final Database database;

  SqlCubeFilterGuard(Database database) {
    this.database = database;
  }

  void check(TableMetadata table, Filter filter) {
    if (filter == null) {
      return;
    }
    boolean viewer = CubeGrant.levelOf(database, table) == CubeGrant.Level.VIEWER;
    if (filter.getColumn() == null) {
      checkGroup(table, filter, viewer);
    } else if (filter.getOperator() != null) {
      if (!viewer) {
        checkLeaf(table, filter);
      }
    } else {
      checkThroughLink(table, filter);
    }
  }

  private void checkGroup(TableMetadata table, Filter filter, boolean viewer) {
    Operator operator = filter.getOperator();
    if (!viewer && operator != null && operator != Operator.OR && operator != Operator.AND) {
      throw refused(table, operator.getName());
    }
    filter.getSubfilters().forEach(sub -> check(table, sub));
  }

  private void checkLeaf(TableMetadata table, Filter filter) {
    Column column = table.getColumnByNameIncludingSubclasses(filter.getColumn());
    if (column == null) {
      throw refused(table, filter.getColumn());
    }
    if (column.isOntology()) {
      return;
    }
    SqlCubeQuery.Kind kind = SqlCubeQuery.kindOf(column);
    boolean value = kind == SqlCubeQuery.Kind.VALUE;
    boolean range = kind.name().startsWith("BIN_") && RANGES.contains(filter.getOperator());
    if (!value && !range) {
      throw refused(table, column.getName());
    }
    if (range) {
      checkBoundaries(table, column, filter.getValues());
    }
  }

  private static void checkBoundaries(TableMetadata table, Column column, Object[] values) {
    CubeBins bins = CubeBins.of(column);
    for (int i = 0; i + 1 < values.length; i += 2) {
      boolean single =
          values[i] != null
              && values[i + 1] != null
              && String.valueOf(values[i]).equals(String.valueOf(values[i + 1]));
      for (int j = i; j <= i + 1; j++) {
        if (single || (values[j] != null && !bins.isBoundary(values[j]))) {
          throw new MolgenisException(
              "Cube failed: below Viewer a range filter on "
                  + column.getName()
                  + " of table "
                  + table.getTableName()
                  + " must start and end on a bin boundary, or be open, and must hold more than one"
                  + " value. The range is half-open like a bin: from is included, to is not."
                  + " Allowed boundaries: "
                  + bins.describeBoundaries());
        }
      }
    }
  }

  private void checkThroughLink(TableMetadata table, Filter filter) {
    Column column = table.getColumnByNameIncludingSubclasses(filter.getColumn());
    if (column == null || !column.isReference()) {
      return;
    }
    TableMetadata target = column.getRefTable();
    if (!CubeGrant.levelOf(database, target).isAtLeast(CubeGrant.Level.EXISTS)) {
      throw refused(target, column.getName());
    }
    filter.getSubfilters().forEach(sub -> check(target, sub));
  }

  private static MolgenisException refused(TableMetadata table, String what) {
    return new MolgenisException(
        "Cube failed: filter on "
            + what
            + " of table "
            + table.getTableName()
            + " needs Viewer permission. Below Viewer a cube filters only on an ontology, an enum,"
            + " a boolean, or a range of a binned column");
  }
}
