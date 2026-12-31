package org.molgenis.emx2.sql;

import static org.jooq.impl.DSL.*;
import static org.molgenis.emx2.Column.column;
import static org.molgenis.emx2.ColumnType.*;
import static org.molgenis.emx2.ColumnType.REFBACK;
import static org.molgenis.emx2.Constants.FILE_COLUMN_SUFFIXES;
import static org.molgenis.emx2.Constants.MG_TABLECLASS;
import static org.molgenis.emx2.sql.MetadataUtils.*;
import static org.molgenis.emx2.sql.SqlColumnRefArrayExecutor.createRefArrayConstraints;
import static org.molgenis.emx2.sql.SqlColumnRefArrayExecutor.removeRefArrayConstraints;
import static org.molgenis.emx2.sql.SqlColumnRefExecutor.createRefConstraints;
import static org.molgenis.emx2.sql.SqlTableMetadataExecutor.checkNoColumnWithSameNameExistsInSubclass;
import static org.molgenis.emx2.sql.SqlTypeUtils.getPsqlType;
import static org.molgenis.emx2.sql.SqlTypeUtils.getTypedValue;
import static org.molgenis.emx2.utils.JavaScriptUtils.executeJavascript;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.jooq.*;
import org.jooq.Record;
import org.jooq.Table;
import org.molgenis.emx2.*;

public final class SqlColumnExecutor {
  private SqlColumnExecutor() {
    // hide
  }

  public static void executeSetRequired(DSLContext jooq, Column column) {
    boolean isRequired = column.isRequired();
    if (column.isReference()) {
      isRequired = column.getReferences().stream().allMatch(Reference::isRequired) && isRequired;
    } else
    // if has default, we will first update all 'null' to default
    if (column.isRequired() && column.getDefaultValue() != null) {
      jooq.update(column.getJooqTable())
          .set(column.getJooqField(), column.getDefaultValue())
          .where(column.getJooqField().isNull())
          .execute();
    }
    // in case of FILE we have to add all parts
    if (column.isFile()) {
      for (Field<?> f : column.getJooqFileFields()) {
        executeSetRequired(jooq, column.getJooqTable(), f, column.isRequired());
      }
    }
    // simply add set nullability
    else {
      if (column.isReference()) {
        for (Reference ref : column.getReferences()) {
          executeSetRequired(jooq, column.getJooqTable(), ref.getJooqField(), isRequired);
        }
      } else {
        executeSetRequired(jooq, column.getJooqTable(), column.getJooqField(), isRequired);
      }
    }
  }

  private static void executeSetRequired(
      DSLContext jooq, Table<?> table, Field<?> field, boolean required) {
    if (required) {
      jooq.alterTable(table).alterColumn(field).setNotNull().execute();
    } else {
      jooq.alterTable(table).alterColumn(field).dropNotNull().execute();
    }
  }

  public static String getJoinTableName(Column column) {
    return column.getTable().getTableName() + "-" + column.getName();
  }

  static void executeAlterName(DSLContext jooq, Column oldColumn, Column newColumn) {
    // asumes validated before
    if (!oldColumn.getName().equals(newColumn.getName())) {
      if (newColumn.isFile()) {
        for (String suffix : FILE_COLUMN_SUFFIXES) {
          jooq.execute(
              "ALTER TABLE {0} RENAME COLUMN {1} TO {2}",
              newColumn.getJooqTable(),
              field(name(oldColumn.getName() + suffix)),
              field(name(newColumn.getName() + suffix)));
        }
      } else {
        jooq.execute(
            "ALTER TABLE {0} RENAME COLUMN {1} TO {2}",
            newColumn.getJooqTable(),
            field(name(oldColumn.getName())),
            field(name(newColumn.getName())));
      }

      // also apply to subclasses if pkey (using sql otherwise too expensive)
      if (newColumn.isPrimaryKey() && newColumn.getTable().getColumn(MG_TABLECLASS) != null) {
        TableMetadata rootTable = newColumn.getTable();
        // retrieve using recursive common table expression (CTE):
        // https://www.postgresql.org/docs/current/queries-with.html#QUERIES-WITH-RECURSIVE
        List<Record> tableList =
            jooq
                .fetch(
                    """
                      WITH RECURSIVE RecursiveCTE AS (
                          SELECT table_schema,table_name,table_inherits
                          FROM "MOLGENIS"."table_metadata"
                          WHERE table_schema={0} AND table_name={1}
                          UNION ALL
                          SELECT t.table_schema,t.table_name,t.table_inherits
                          FROM "MOLGENIS"."table_metadata" t
                                   JOIN RecursiveCTE r ON r.table_schema = COALESCE(t.import_schema,t.table_schema) AND r.table_name = ANY(t.table_inherits)
                      )
                      SELECT *
                      FROM RecursiveCTE WHERE table_inherits IS NOT NULL;
                    """,
                    rootTable.getSchemaName(), rootTable.getTableName())
                .stream()
                .toList();
        for (Record subclassRecord : tableList) {
          jooq.execute(
              "ALTER TABLE {0} RENAME COLUMN {1} TO {2}",
              table(
                  name(
                      subclassRecord.get(TABLE_SCHEMA, String.class),
                      subclassRecord.get(TABLE_NAME, String.class))),
              field(name(oldColumn.getName())),
              field(name(newColumn.getName())));
        }
      }
    }
  }

  static void executeAlterType(DSLContext jooq, Column oldColumn, Column newColumn) {
    Table<?> table = newColumn.getTable().getJooqTable();

    if (oldColumn.getColumnType().getBaseType().equals(newColumn.getColumnType().getBaseType())) {
      return; // nothing to do
    }

    // catch cases we do not support
    if (oldColumn.isFile() && !newColumn.isFile() || !oldColumn.isFile() && newColumn.isFile()) {
      throw new MolgenisException(
          "Alter type for column '"
              + newColumn.getName()
              + "' failed: Cannot convert from or to binary");
    }

    // pre changes
    if (oldColumn.isRefArray()) {
      // if ref_array drop the index
      jooq.execute(
          "DROP INDEX {0}",
          name(oldColumn.getSchemaName(), table.getName() + "/" + oldColumn.getName()));
      // and drop trigger
    }

    // change the type
    if (newColumn.isHeading() && !oldColumn.isHeading()) {
      // if changed to heading, drop
      executeRemoveColumn(jooq, oldColumn);
    } else if (oldColumn.isHeading() && !newColumn.isHeading()) {
      executeCreateColumn(jooq, newColumn);
    } else if (!newColumn.isHeading()) {
      alterField(
          jooq,
          table,
          oldColumn.getName(),
          oldColumn.getJooqField().getDataType(),
          newColumn.getJooqField().getDataType(),
          getPsqlType(newColumn));
    }

    // post changes
    if (newColumn.isRefArray()) {
      executeCreateRefArrayIndex(jooq, table, newColumn.getJooqField());
    }

    SqlTableMetadataExecutor.updateSearchIndexTriggerFunction(
        jooq, newColumn.getTable(), newColumn.getTableName());
  }

  static void alterField(
      DSLContext jooq,
      Table<?> table,
      String columnName,
      DataType<?> oldType,
      DataType<?> newType,
      String postgresType) {

    // change the raw type
    if (!newType.equals(oldType)) {
      if (newType.isArray() && !oldType.isArray()) {
        jooq.execute(
            "ALTER TABLE {0} ALTER COLUMN {1} TYPE {2} USING array[{1}::{3}]",
            table,
            name(columnName),
            keyword(postgresType),
            keyword(postgresType.replace("[]", ""))); // non-array type needed
      } else {
        jooq.execute(
            "ALTER TABLE {0} ALTER COLUMN {1} TYPE {2} USING {1}::{2}",
            table, name(columnName), keyword(postgresType));
      }
    }
  }

  static void executeCreateColumn(DSLContext jooq, Column column) {
    String current = column.getName(); // for composite ref errors
    try {
      // create the column
      if (column.isReference() && !column.isRefback()) {
        if (column.isOntology()) {
          createOntologyTable(column);
        }
        for (Reference ref : column.getReferences()) {
          current = ref.getColumnName();
          // check if reference name already exists, composite ref may reuse columns
          // either other column, or a part of a reference
          if (!ref.isOverlapping()) {
            jooq.alterTable(column.getJooqTable()).addColumn(ref.getJooqField()).execute();
            if (column.isRefArray()) {
              executeCreateRefArrayIndex(jooq, column.getJooqTable(), ref.getJooqField());
            }
          }
        }

        // we only have hard not null in case of primary key
        if (column.isPrimaryKey()) {
          executeSetRequired(jooq, column);
        }
      } else if (column.isFile()) {
        for (Field<?> f : column.getJooqFileFields()) {
          jooq.alterTable(column.getJooqTable()).addColumn(f).execute();
        }
      } else if (!column.isHeading() && !column.isRefback()) {
        jooq.alterTable(column.getJooqTable()).addColumn(column.getJooqField()).execute();
        executeSetDefaultValue(jooq, column);

        // we only have hard not null in case of primary key
        if (column.isPrimaryKey()) {
          executeSetRequired(jooq, column);
        }
      }

      saveColumnMetadata(jooq, column);

      // update the metadata with added column and put back schema info
      TableMetadata tableMetadata = loadTable(jooq, column.getSchemaName(), column.getTableName());
      tableMetadata.setSchema(column.getSchema());

      // central constraints
      SqlTableMetadataExecutor.updateSearchIndexTriggerFunction(
          jooq, tableMetadata, column.getTableName());
    } catch (Exception e) {
      if (e.getMessage() != null && e.getMessage().contains("null values")) {
        throw new MolgenisException(
            "Create column '"
                + column.getTableName()
                + "."
                + current
                + "' failed:"
                + e.getMessage()
                + ". You might want to set nullable=TRUE or add a default value to update existing rows.");
      } else {
        throw new SqlMolgenisException(
            "Create column '" + column.getTableName() + "." + current + "' failed", e);
      }
    }
  }

  public static void createOntologyTable(Column column) {
    SchemaMetadata schema = column.getSchema();
    if (column.getRefTableName() == null) {
      throw new MolgenisException(
          String.format(
              "Create of column '%s.%s' failed: refTable must be defined for columns of type '%s'",
              column.getTableName(), column.getName(), column.getColumnType()));
    }
    // check table doesn't exist
    SchemaMetadata refSchema = schema;
    if (column.getRefSchemaName() != null) {
      try {
        refSchema = schema.getSchemaMetadataProvider().getSchemaMetadata(column.getRefSchemaName());
        if (refSchema == null) {
          throw new MolgenisException("Unable to find Schema");
        }
      } catch (MolgenisException e) {
        throw new MolgenisException(
            "refSchema '" + column.getRefSchemaName() + "' does not exist or permission denied");
      }
    }
    if (refSchema.getTableMetadata(column.getRefTableName()) == null) {
      TableMetadata tm =
          getOntologyTableDefinition(
              column.getRefTableName(), column.getLabels(), column.getDescriptions());
      // create the table
      refSchema.create(tm);
    }
  }

  public static TableMetadata getOntologyTableDefinition(
      String name, Map<String, String> labels, Map<String, String> descriptions) {
    return new TableMetadata(name)
        .setLabels(labels)
        .setDescriptions(descriptions)
        .setTableType(TableType.ONTOLOGIES)
        .add(
            column("order")
                .setType(INT)
                .setDescription("Order of this term within the code system")
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C42680"),
            column("name")
                .setPkey()
                .setRequired(true)
                .setDescription("Unique name of the term within this table")
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C42614"),
            column("label")
                // .setKey(2) when we upgrade to psql 15 so we can allow parent == null in
                // constraint so we can ensure unique labels on each level
                .setDescription("User-friendly label for this term. Should be unique in parent")
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C45561"),
            column("tags")
                .setType(STRING_ARRAY)
                .setDescription("Any tags that you might need to slice and dice the ontology"),
            column("parent")
                // .setKey(2)  when we upgrade to psql 15 so we can allow parent == null in
                // constraint
                .setType(REF)
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C80013")
                .setRefTable(name)
                .setDescription("The parent term, in case this code exists in a hierarchy"),
            column("codesystem")
                // we allow that multiple terms link to same code
                // however, in principle we might have cases where we need multiple codes or even
                // more complex semantics?
                .setRequired(false)
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C70895")
                .setDescription("Abbreviation of the code system/ontology this term belongs to"),
            column("code")
                .setRequired(false)
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C25162")
                .setDescription("Identifier used for this term within this code system/ontology"),
            column("ontologyTermURI")
                // we allow that multiple terms link to same purl
                .setType(HYPERLINK)
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C114456")
                .setRequired(false)
                .setDescription("Reference to structured definition of this term"),
            column("definition")
                .setType(TEXT)
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C42777")
                .setDescription("A concise explanation of the meaning of this term"),
            column("children")
                .setType(REFBACK)
                .setSemantics("http://purl.obolibrary.org/obo/NCIT_C90504")
                .setRefTable(name)
                .setDescription("Child terms, in case this term is the parent of other terms")
                .setRefBack("parent"));
  }

  private static void validateKeyNotAddedToSubclass(Column column) {
    TableMetadata table = column.getTable();
    if (!column.isPrimaryKey()
        || column.isAutoId()
        || table == null
        || !table.isSubclass()
        || column.isInherited()) {
      return;
    }
    throw new MolgenisException(
        String.format(
            "Cannot make column '%s.%s' part of the primary key: table '%s' extends '%s' and a"
                + " subclass shares the primary key of its root table '%s'",
            table.getTableName(),
            column.getName(),
            table.getTableName(),
            table.getInheritName(),
            table.getRootTable().getTableName()));
  }

  static void validateModuleFamily(Column c) {
    TableMetadata table = c.getTable();
    if (c.getColumnType().isModule() && !table.getInheritNames().isEmpty()) {
      throw new MolgenisException(
          "Column "
              + c.getTableName()
              + "."
              + c.getName()
              + " is invalid: "
              + c.getColumnType()
              + " can only be declared on the root table");
    }
    TableMetadata root = table.getRootTable();
    if (table.getTableType() == TableType.MODULE) {
      checkNoColumnWithSameNameExistsInSubclass(
          c.getName(), root, table, ((SqlSchemaMetadata) root.getSchema()).getJooq());
    } else {
      root.getModuleTables().stream()
          .filter(module -> module.getLocalColumn(c.getName()) != null)
          .findFirst()
          .ifPresent(
              module -> {
                throw new MolgenisException(
                    String.format(
                        "Cannot create column '%s.%s' because this column name already exists in module '%s'",
                        c.getTableName(), c.getName(), module.getTableName()));
              });
    }
    SqlTableMetadata.validateColumnIdentifierIsFree(columnsBesideModules(table, root), c);
  }

  // the columns a column of this table can collide with because one of the two is in a module
  private static List<Column> columnsBesideModules(TableMetadata table, TableMetadata root) {
    if (table.getTableType() != TableType.MODULE) {
      return root.getColumnsOfModules();
    }
    return root.getColumnsIncludingSubclassesAndModulesExcludingHeadings().stream()
        .filter(column -> !column.getTableName().equals(table.getTableName()))
        .toList();
  }

  private static void validateAllowedValues(Column c) {
    String[] values = c.getAllowedValues();
    boolean hasValues = values != null && values.length > 0;
    boolean isModule = c.getColumnType().isModule();
    if (!c.getColumnType().isEnum() && !isModule) {
      if (hasValues) {
        throw new MolgenisException(
            "allowedValues can only be set on ENUM or ENUM_ARRAY, not on " + c.getColumnType());
      }
      c.setAllowedValues((String[]) null);
      return;
    }
    if (!hasValues && isModule) {
      c.setAllowedValues((String[]) null);
      return;
    }
    if (!hasValues) {
      throw new MolgenisException(
          c.getColumnType() + " requires at least one value in 'allowedValues'");
    }
    if (Arrays.stream(values).anyMatch(v -> v == null || v.isBlank())) {
      throw new MolgenisException("'allowedValues' cannot contain a blank value");
    }
    String[] trimmed = Arrays.stream(values).map(String::trim).toArray(String[]::new);
    if (Arrays.stream(trimmed).distinct().count() != trimmed.length) {
      throw new MolgenisException(
          "'allowedValues' cannot contain duplicates: '" + String.join("', '", trimmed) + "'");
    }
    if (isModule) {
      validateModuleNames(c, trimmed);
    }
    c.setAllowedValues(trimmed);
  }

  private static void validateModuleNames(Column c, String[] names) {
    Set<String> modules =
        c.getTable().getModuleTables().stream()
            .map(TableMetadata::getTableName)
            .collect(Collectors.toSet());
    for (String name : names) {
      if (!modules.contains(name)) {
        throw new MolgenisException(
            "'" + name + "' in 'allowedValues' is not a module of table " + c.getTableName());
      }
    }
  }

  static void validateDisplay(Column c) {
    ColumnType type = c.getColumnType();
    String problem = null;
    ColumnDisplay display = c.getDisplay();
    if (display != null && display.isLayout()) {
      if (!type.isReference() || type == ONTOLOGY || type == ONTOLOGY_ARRAY) {
        problem = "display " + display + " can only be set on a reference column, not on " + type;
      }
    } else if (display != null && c.isHeading()) {
      problem = "display " + display + " cannot be set on a " + type + " column";
    } else if (display == ColumnDisplay.TITLE && type == FILE) {
      problem = "display " + display + " cannot be set on a " + type + " column";
    } else if (display == ColumnDisplay.LOGO && type != FILE) {
      problem = "display " + display + " can only be set on a FILE column, not on " + type;
    }
    if (problem != null) {
      throw new MolgenisException(
          "Column " + c.getTableName() + "." + c.getName() + " is invalid: " + problem);
    }
  }

  static void validateColumn(Column c) {
    try {
      if (c.getName() == null) {
        throw new MolgenisException("Add column failed: Column name cannot be null");
      }
      if (c.getKey() > 0 && c.getTable().getKeyFields(c.getKey()).size() > 1 && !c.isRequired()) {
        throw new MolgenisException(
            "unique on column '"
                + c.getTableName()
                + "."
                + c.getName()
                + "' failed: When key spans multiple columns, none of the columns can be nullable");
      }
      validateKeyNotAddedToSubclass(c);
      if (c.isReference() && !c.isOntology() && c.getRefTableName() == null) {
        throw new MolgenisException(
            String.format(
                "Add column '%s.%s' failed: 'refTable' required for columns of type REF, REF_ARRAY, REFBACK (tried to find: %s:%s)",
                c.getTableName(), c.getName(), c.getRefSchemaName(), c.getRefTableName()));
      }
      if (c.isRefback() && c.getRefBack() == null) {
        throw new MolgenisException(
            "Refback is null for column " + c.getTableName() + "." + c.getName());
      }
      if (c.isRefback() && c.getRefBackColumn() == null) {
        throw new MolgenisException(
            "Refback '" + c.getRefTableName() + "." + c.getRefBack() + "' could not be found.");
      }
      if (c.isRefback() && !c.getRefBackColumn().isReference()) {
        throw new MolgenisException(
            "Refback column '" + c.getRefBackColumn() + "' is not of type reference");
      }
      if (c.isRefback()
          && c.getRefBackColumn().isRef()
          && !c.getTable().getAllInheritNames().contains(c.getRefBackColumn().getRefTableName())) {
        throw new MolgenisException(
            "Refback '"
                + c.getRefTableName()
                + "."
                + c.getRefBack()
                + "' is not a reference to table "
                + c.getTableName()
                + " or any of its inherited tables");
      }
      if (c.getRefTableName() != null && !c.isReference()) {
        throw new MolgenisException(
            "Cannot set refTable '"
                + c.getRefTableName()
                + "' for column '"
                + c.getName()
                + "': is not a reference but a "
                + c.getColumnType());
      }
      if (c.getRefLink() != null) {
        if (c.getTable().getColumn(c.getRefLink()) == null) {
          throw new MolgenisException(
              String.format(
                  "Add column '%s.%s' failed: refLink '%s' column cannot be found",
                  c.getTableName(), c.getName(), c.getRefLink()));
        }
        Column refLink = c.getTable().getColumn(c.getRefLink());
        if (!refLink.isRef() && !refLink.isRefArray()) {
          throw new MolgenisException(
              String.format(
                  "Add column '%s.%s' failed: refLink %s is not a REF,REF_ARRAY",
                  c.getTableName(), c.getName(), c.getRefLink()));
        }
        AtomicBoolean foundOverlap = new AtomicBoolean(false);
        refLink
            .getReferences()
            .forEach(
                ref -> {
                  c.getReferences()
                      .forEach(
                          ref2 -> {
                            if (ref.getTargetTable().equals(ref2.getTargetTable())) {
                              foundOverlap.set(true);
                            }
                          });
                });
        if (!foundOverlap.get()) {
          throw new MolgenisException(
              String.format(
                  "Add column '%s.%s' failed: refLink '%s' does not have overlapping refTable with '%s'",
                  c.getTableName(), c.getName(), c.getRefLink(), c.getName()));
        }
      }
      validateAllowedValues(c);
      // fix required
      if (c.getKey() == 1 && !c.isRequired()) {
        c.setRequired(true);
      }
    } catch (MolgenisException e) {
      throw new MolgenisException(
          "Column " + c.getTableName() + "." + c.getName() + " is invalid: " + e.getMessage());
    }
  }

  private static void executeCreateRefArrayIndex(DSLContext jooq, Table<?> table, Field<?> field) {
    jooq.execute(
        "CREATE INDEX {0} ON {1} USING GIN( {2} )",
        name(table.getName() + "/" + field.getName()), table, field);
  }

  static void executeCreateRefConstraints(DSLContext jooq, Column column) {
    if (column.isRef()) {
      createRefConstraints(jooq, column);
    } else if (column.isRefArray()) {
      createRefArrayConstraints(jooq, column);
    }
  }

  static void executeRemoveColumn(DSLContext jooq, Column column) {
    executeRemoveRefConstraints(jooq, column);
    if (column.isFile()) {
      for (Field<?> f : column.getJooqFileFields()) {
        jooq.alterTable(SqlTableMetadataExecutor.getJooqTable(column.getTable()))
            .dropColumnIfExists(f)
            .execute();
      }
    } else if (column.isRef() || column.isRefArray()) {
      // if has refback also drop that automatically
      if (column.getReferenceRefback() != null) {
        executeRemoveColumn(jooq, column.getReferenceRefback());
        ((SqlSchemaMetadata) column.getTable().getSchema())
            .getDatabase()
            .getListener()
            .schemaChanged(column.getReferenceRefback().getSchemaName());
      }
      for (Reference ref : column.getReferences()) {
        // check if reference name already exists, composite ref may reuse columns
        // either other column, or a part of a reference
        if (!ref.isOverlapping()) {
          jooq.alterTable(column.getJooqTable()).dropColumn(ref.getJooqField()).execute();
        }
      }
    } else {
      jooq.alterTable(SqlTableMetadataExecutor.getJooqTable(column.getTable()))
          .dropColumnIfExists(field(name(column.getName())))
          .execute();
    }
    deleteColumn(jooq, column);
  }

  static void executeRemoveRefConstraints(DSLContext jooq, Column column) {
    if (column.isReference()) {
      SqlColumnRefExecutor.removeRefConstraints(jooq, column);
      removeRefArrayConstraints(jooq, column);
    }
  }

  public static void executeSetDefaultValue(DSLContext jooq, Column newColumn) {
    if (newColumn.getDefaultValue() != null && newColumn.isReference()) {
      // we can't do this for references yet
      Object defaultValue = newColumn.getDefaultValue();
      if (newColumn.hasComputedDefaultValue()) {
        defaultValue = executeJavascript(newColumn.getDefaultValueExpression());
      }
      defaultValue = getTypedValue(defaultValue, newColumn.getPrimitiveColumnType());
      jooq.alterTable(newColumn.getJooqTable())
          .alterColumn(newColumn.getJooqField())
          .defaultValue(defaultValue)
          .execute();
      jooq.update(newColumn.getJooqTable())
          .set(newColumn.getJooqField(), defaultValue)
          .where(newColumn.getJooqField().isNull())
          .execute();
    } else {
      // remove default
      jooq.alterTable(newColumn.getJooqTable())
          .alterColumn(newColumn.getJooqField())
          .dropDefault()
          .execute();
    }
  }
}
