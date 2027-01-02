package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.constraint;
import static org.jooq.impl.DSL.name;
import static org.molgenis.emx2.sql.SqlColumnExecutor.validateColumn;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.getJooqTable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import org.jooq.ConstraintForeignKeyOnStep;
import org.jooq.DSLContext;
import org.jooq.Name;
import org.molgenis.emx2.Column;

/** Create ref constraints. Might be composite key so therefore using Column...column parameters. */
public final class SqlColumnRefExecutor {
  private static final int MAX_IDENTIFIER_BYTES = 63;

  private SqlColumnRefExecutor() {
    // hide
  }

  public static void removeRefConstraints(DSLContext jooq, Column column) {
    jooq.alterTable(getJooqTable(column.getTable()))
        .dropConstraintIfExists(getRefConstraintName(column))
        .execute();
    // expensive???
    jooq.execute("DROP INDEX IF EXISTS {0}", name(column.getSchemaName(), getIndexName(column)));
  }

  /**
   * PostgreSQL follows a table rename in the key itself, but the name of the key holds the table.
   */
  public static void renameRefConstraint(DSLContext jooq, Column column, String newRefTableName) {
    String oldName = truncateToIdentifier(getRefConstraintName(column));
    String newName = truncateToIdentifier(getRefConstraintName(column, newRefTableName));
    if (!oldName.equals(newName)) {
      jooq.execute(
          "ALTER TABLE {0} RENAME CONSTRAINT {1} TO {2}",
          getJooqTable(column.getTable()), name(oldName), name(newName));
    }
  }

  private static String truncateToIdentifier(String constraintName) {
    byte[] bytes = constraintName.getBytes(StandardCharsets.UTF_8);
    int length = Math.min(bytes.length, MAX_IDENTIFIER_BYTES);
    while (length > 0 && length < bytes.length && (bytes[length] & 0xC0) == 0x80) {
      length--;
    }
    return new String(bytes, 0, length, StandardCharsets.UTF_8);
  }

  public static void createRefConstraints(DSLContext jooq, Column refColumn) {
    validateColumn(refColumn);
    Name fkeyConstraintName = name(getRefConstraintName(refColumn));
    Name thisTable = getJooqTable(refColumn.getTable()).getQualifiedName();
    List<Name> thisColumns =
        refColumn.getReferences().stream()
            .map(c -> name(c.getColumnName()))
            .collect(Collectors.toList());
    List<Name> otherColumns =
        refColumn.getReferences().stream()
            .map(c -> name(c.getReferencedColumnName()))
            .collect(Collectors.toList());

    Name fkeyTable = name(refColumn.getRefTable().getSchemaName(), refColumn.getRefTableName());

    ConstraintForeignKeyOnStep constraint =
        constraint(fkeyConstraintName)
            .foreignKey(thisColumns.toArray(new Name[0]))
            .references(fkeyTable, otherColumns.toArray(new Name[0]))
            .onUpdateCascade();
    if (refColumn.isCascadeDelete()) {
      constraint = constraint.onDeleteCascade();
    }

    jooq.alterTable(getJooqTable(refColumn.getTable())).add(constraint).execute();

    jooq.execute(
        "ALTER TABLE {0} ALTER CONSTRAINT {1} DEFERRABLE INITIALLY IMMEDIATE",
        thisTable, fkeyConstraintName);

    jooq.createIndex(getIndexName(refColumn))
        .on(thisTable, thisColumns.toArray(new Name[0]))
        .execute();
  }

  //  static void validateRef(Column... column) {
  //    Column column1 = column[0];
  //    String refTableName = column1.getRefTableName();
  //    String columnNames =
  //        List.of(column).stream().map(Column::getName).collect(Collectors.joining(","));
  //
  //    // check if refTable exists
  //    if (refTableName == null) {
  //      throw new MolgenisException(
  //          "Create column failed: Create of column(s) '"
  //              + columnNames
  //              + "' failed because RefTableName was not set");
  //    }
  //
  //    // check if other end has primary key
  //    if (column1.getRefTable().getPrimaryKeys().isEmpty()) {
  //      throw new MolgenisException(
  //          "Create column failed: Create of column '"
  //              + columnNames
  //              + "' failed because other table has no primary key set");
  //    }
  //  }

  private static String getIndexName(Column... column) {
    Column column1 = column[0];
    return column1.getTable().getTableName()
        + "_"
        + List.of(column).stream().map(Column::getName).collect(Collectors.joining(","))
        + "_FKINDEX";
  }

  private static String getRefConstraintName(Column column) {
    return getRefConstraintName(column, column.getRefTableName());
  }

  private static String getRefConstraintName(Column column, String refTableName) {
    return column.getTable().getTableName()
        + "."
        + column.getName()
        + " REFERENCES "
        + refTableName;
  }
}
