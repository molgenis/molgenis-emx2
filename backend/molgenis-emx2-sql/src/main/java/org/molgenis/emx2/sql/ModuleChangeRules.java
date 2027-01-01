package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.ColumnType.MODULE_ARRAY;

import java.util.Arrays;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.molgenis.emx2.*;

/** Schema changes that would lose the data of a subclass or module, or leave it without a row. */
final class ModuleChangeRules {

  private ModuleChangeRules() {}

  static void refuseRename(TableMetadata table) {
    if (table.getTableType() == TableType.MODULE) {
      throw new MolgenisException(
          "Cannot rename table '"
              + table.getTableName()
              + "': rename of a module is not supported");
    }
  }

  static void requireDroppable(SqlTableMetadata table) {
    if (table.getInheritNames().isEmpty()) {
      return;
    }
    boolean isModule = table.getTableType() == TableType.MODULE;
    if (isModule) {
      requireNotNamedInAllowedValues(table);
    }
    if (table.getJooq().fetchExists(table.getJooqTable())) {
      throw new MolgenisException(
          isModule
              ? "Cannot drop module '" + table.getTableName() + "': there is a row that selects it"
              : "Cannot drop table '"
                  + table.getTableName()
                  + "': it extends another table and still has rows, delete these rows first");
    }
  }

  private static void requireNotNamedInAllowedValues(TableMetadata module) {
    String name = module.getTableName();
    for (Column column : module.getRootTable().getModuleColumns()) {
      String[] allowed = column.getAllowedValues();
      if (allowed != null && Arrays.asList(allowed).contains(name)) {
        throw new MolgenisException(
            "Cannot drop module '"
                + name
                + "': it is named in allowedValues of column '"
                + column.getName()
                + "'");
      }
    }
  }

  static void requireSameKindOfColumn(Column oldColumn, Column newColumn) {
    ColumnType oldType = oldColumn.getColumnType();
    ColumnType newType = newColumn.getColumnType();
    if (oldType != newType && (oldType.isModule() || newType.isModule())) {
      throw new MolgenisException(
          "Alter column '"
              + oldColumn.getName()
              + "' failed: cannot change "
              + oldType
              + " into "
              + newType
              + ", a module column keeps its type and no other column can become a module column");
    }
  }

  static void requireNoSelections(Column column, DSLContext jooq) {
    if (!column.getColumnType().isModule()) {
      return;
    }
    if (jooq.fetchExists(column.getTable().getJooqTable(), selectsAModule(column))) {
      throw new MolgenisException(
          "Cannot drop column '" + column.getName() + "': there is a row that selects a module");
    }
  }

  private static Condition selectsAModule(Column column) {
    Field<Object> value = field(name(column.getName()));
    if (column.getColumnType() == MODULE_ARRAY) {
      return condition("cardinality({0}) > 0", value);
    }
    return condition("{0} <> ''", value);
  }
}
