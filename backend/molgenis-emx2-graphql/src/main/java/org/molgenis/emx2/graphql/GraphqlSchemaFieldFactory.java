package org.molgenis.emx2.graphql;

import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.graphql.GraphqlAdminFieldFactory.mapSettingsToGraphql;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.Status.SUCCESS;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.typeForMutationResult;
import static org.molgenis.emx2.graphql.GraphqlConstants.*;
import static org.molgenis.emx2.graphql.GraphqlConstants.ASYNC;
import static org.molgenis.emx2.graphql.GraphqlConstants.DESCRIPTION;
import static org.molgenis.emx2.graphql.GraphqlConstants.INHERITED;
import static org.molgenis.emx2.graphql.GraphqlConstants.KEY;
import static org.molgenis.emx2.json.JsonUtil.jsonToSchema;
import static org.molgenis.emx2.settings.ReportUtils.getReportAsJson;
import static org.molgenis.emx2.settings.ReportUtils.getReportCount;

import com.fasterxml.jackson.databind.ObjectMapper;
import graphql.Scalars;
import graphql.schema.*;
import java.io.IOException;
import java.util.*;
import java.util.stream.Stream;
import org.molgenis.emx2.*;
import org.molgenis.emx2.json.JsonUtil;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.tasks.Task;
import org.molgenis.emx2.tasks.TaskService;

public class GraphqlSchemaFieldFactory {

  public static final GraphQLInputObjectType inputSettingsMetadataType =
      new GraphQLInputObjectType.Builder()
          .name("MolgenisSettingsInput")
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(TABLE_ID)
                  .type(Scalars.GraphQLString)
                  .description("Optional, if a setting should be applied on level of tableId"))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(KEY).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(VALUE).type(Scalars.GraphQLString))
          .build();
  public static final GraphQLInputObjectType inputLanguageValueType =
      new GraphQLInputObjectType.Builder()
          .name("MolgenisLanguageValueInput")
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(LOCALE)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(VALUE).type(Scalars.GraphQLString))
          .build();
  public static final GraphQLType outputSettingsType =
      new GraphQLObjectType.Builder()
          .name("MolgenisSettingsType")
          .field(GraphQLFieldDefinition.newFieldDefinition().name(KEY).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(VALUE).type(Scalars.GraphQLString))
          .build();
  public static final GraphQLType outputLanguageValueType =
      new GraphQLObjectType.Builder()
          .name("MolgenisLanguageValueType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(LOCALE).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(VALUE).type(Scalars.GraphQLString))
          .build();
  static final GraphQLType changesMetadataType =
      new GraphQLObjectType.Builder()
          .name("ChangesType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(OPERATION)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(STAMP).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(USERID).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(TABLENAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(OLD_ROW_DATA)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(NEW_ROW_DATA)
                  .type(Scalars.GraphQLString))
          .build();

  private static final GraphQLInputObjectType inputDropColumnType =
      new GraphQLInputObjectType.Builder()
          .name("DropColumnInput")
          .field(
              GraphQLInputObjectField.newInputObjectField().name(TABLE).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(COLUMN)
                  .type(Scalars.GraphQLString))
          .build();
  static final GraphQLInputObjectType inputDropSettingType =
      new GraphQLInputObjectType.Builder()
          .name("DropSettingsInput")
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(TABLE_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(KEY).type(Scalars.GraphQLString))
          .build();
  static final GraphQLType outputPermissionType =
      new GraphQLObjectType.Builder()
          .name("MolgenisPermissionType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(TABLE).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(SELECT).type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(INSERT).type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(UPDATE).type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(DELETE).type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(IS_ROW_LEVEL)
                  .type(Scalars.GraphQLBoolean))
          .build();

  static final GraphQLType outputRolesType =
      new GraphQLObjectType.Builder()
          .name("MolgenisRolesType")
          .field(GraphQLFieldDefinition.newFieldDefinition().name(NAME).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(SYSTEM).type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(PERMISSIONS)
                  .type(GraphQLList.list(outputPermissionType)))
          .build();

  private static final GraphQLInputObjectType inputPermissionType =
      new GraphQLInputObjectType.Builder()
          .name("MolgenisPermissionInput")
          .field(
              GraphQLInputObjectField.newInputObjectField().name(TABLE).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(SELECT)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(INSERT)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(UPDATE)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(DELETE)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(IS_ROW_LEVEL)
                  .type(Scalars.GraphQLBoolean))
          .build();

  private static final GraphQLInputObjectType inputRoleType =
      new GraphQLInputObjectType.Builder()
          .name("MolgenisRoleInput")
          .field(
              GraphQLInputObjectField.newInputObjectField().name(NAME).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(PERMISSIONS)
                  .type(GraphQLList.list(inputPermissionType)))
          .build();

  static final GraphQLType userRolesType =
      new GraphQLObjectType.Builder()
          .name("MolgenisUserRolesType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SCHEMA_ID)
                  .type(Scalars.GraphQLString))
          .field(GraphQLFieldDefinition.newFieldDefinition().name(ROLE).type(Scalars.GraphQLString))
          .build();

  private static final GraphQLType outputMembersMetadataType =
      new GraphQLObjectType.Builder()
          .name("MolgenisMembersType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(EMAIL).type(Scalars.GraphQLString))
          .field(GraphQLFieldDefinition.newFieldDefinition().name(ROLE).type(Scalars.GraphQLString))
          .build();
  private static final GraphQLObjectType outputColumnMetadataType =
      new GraphQLObjectType.Builder()
          .name("MolgenisColumnType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(TABLE).type(Scalars.GraphQLString))
          .field(GraphQLFieldDefinition.newFieldDefinition().name(NAME).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(LABEL).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(SECTION).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(HEADING).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(DESCRIPTION)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(LABELS)
                  .type(GraphQLList.list(outputLanguageValueType)))
          .field(GraphQLFieldDefinition.newFieldDefinition().name(ID).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(DESCRIPTIONS)
                  .type(GraphQLList.list(outputLanguageValueType)))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(COLUMN_FORM_LABEL)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(COLUMN_DISPLAY)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(COLUMN_POSITION)
                  .type(Scalars.GraphQLInt))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(COLUMN_TYPE)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(INHERITED)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(Constants.KEY)
                  .type(Scalars.GraphQLInt))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REQUIRED)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(DEFAULT_VALUE)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_SCHEMA_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_SCHEMA_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_TABLE_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_TABLE_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_LINK_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_LINK_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_BACK_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_BACK_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_LABEL)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(REF_LABEL_DEFAULT)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(CASCADE_DELETE)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(VALIDATION_EXPRESSION)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(VISIBLE_EXPRESSION)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(READONLY)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(COMPUTED)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SEMANTICS)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(ALLOWED_VALUES)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .build();
  private static final GraphQLObjectType outputTableType =
      new GraphQLObjectType.Builder()
          .name("MolgenisTableType")
          .field(GraphQLFieldDefinition.newFieldDefinition().name(NAME).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition().name(LABEL).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(ROW_LABEL_TEMPLATE)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(DESCRIPTION)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(LABELS)
                  .type(GraphQLList.list(outputLanguageValueType)))
          .field(GraphQLFieldDefinition.newFieldDefinition().name(ID).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SCHEMA_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(INHERIT_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(INHERIT_NAMES)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(INHERIT_SCHEMA_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(INHERIT_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(DESCRIPTIONS)
                  .type(GraphQLList.list(outputLanguageValueType)))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(COLUMNS)
                  .type(GraphQLList.list(outputColumnMetadataType)))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SETTINGS)
                  .type(GraphQLList.list(outputSettingsType)))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SEMANTICS)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(TABLE_TYPE)
                  .type(Scalars.GraphQLString))
          .build();

  private final GraphQLInputObjectType inputMembersMetadataType =
      new GraphQLInputObjectType.Builder()
          .name("MolgenisMembersInput")
          .field(
              GraphQLInputObjectField.newInputObjectField().name(EMAIL).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(ROLE).type(Scalars.GraphQLString))
          .build();
  private final GraphQLInputObjectType inputColumnMetadataType =
      new GraphQLInputObjectType.Builder()
          .name("MolgenisColumnInput")
          .field(
              GraphQLInputObjectField.newInputObjectField().name(TABLE).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(NAME).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(LABELS)
                  .type(GraphQLList.list(inputLanguageValueType)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(COLUMN_FORM_LABEL)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(COLUMN_DISPLAY)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(COLUMN_TYPE)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(COLUMN_POSITION)
                  .type(Scalars.GraphQLInt))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(Constants.KEY)
                  .type(Scalars.GraphQLInt))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(REQUIRED)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(DEFAULT_VALUE)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(REF_SCHEMA_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(REF_TABLE_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(REF_LINK_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(REF_BACK_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(REF_LABEL)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(OLD_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(CASCADE_DELETE)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(DESCRIPTIONS)
                  .type(GraphQLList.list(inputLanguageValueType)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(VALIDATION_EXPRESSION)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(VISIBLE_EXPRESSION)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(READONLY)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(COMPUTED)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(SEMANTICS)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(ALLOWED_VALUES)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(DROP).type(Scalars.GraphQLBoolean))
          .build();
  private final GraphQLInputObjectType inputTableMetadataType =
      new GraphQLInputObjectType.Builder()
          .name("MolgenisTableInput")
          .field(
              GraphQLInputObjectField.newInputObjectField().name(NAME).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(LABELS)
                  .type(GraphQLList.list(inputLanguageValueType)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(OLD_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(DROP).type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(INHERIT_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(INHERIT_NAMES)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(INHERIT_SCHEMA_NAME)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(DESCRIPTIONS)
                  .type(GraphQLList.list(inputLanguageValueType)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(SEMANTICS)
                  .type(GraphQLList.list(Scalars.GraphQLString)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(COLUMNS)
                  .type(GraphQLList.list(inputColumnMetadataType)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(SETTINGS)
                  .type(GraphQLList.list(inputSettingsMetadataType)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(TABLE_TYPE)
                  .type(Scalars.GraphQLString))
          .build();

  static Map<String, Object> roleToMap(Role role) {
    Map<String, Object> roleMap = new LinkedHashMap<>();
    roleMap.put(NAME, role.name());
    roleMap.put(SYSTEM, role.isSystemRole());
    roleMap.put(PERMISSIONS, permissionsToList(role));
    return roleMap;
  }

  static List<Map<String, Object>> permissionsToList(Role role) {
    return role.permissions().stream()
        .map(
            p -> {
              Map<String, Object> permMap = new LinkedHashMap<>();
              permMap.put(TABLE, p.table());
              permMap.put(SELECT, p.select());
              permMap.put(INSERT, p.insert());
              permMap.put(UPDATE, p.update());
              permMap.put(DELETE, p.delete());
              permMap.put(IS_ROW_LEVEL, p.isRowLevel());
              return permMap;
            })
        .toList();
  }

  private static DataFetcher<?> queryFetcher(Schema schema) {
    return dataFetchingEnvironment -> {

      // add tables
      String json = JsonUtil.schemaToJson(schema.getMetadata(), false);
      Map<String, Object> result = new ObjectMapper().readValue(json, Map.class);

      // add members
      List<Map<String, String>> members = new ArrayList<>();
      for (Member m : schema.getMembers()) {
        members.add(Map.of("email", m.getUsername().value(), "role", m.getRole()));
      }
      result.put(MEMBERS, members);

      // add roles with permissions (visible to all; system roles show their effective permissions)
      result.put(
          ROLES, schema.getRoleInfos().stream().map(GraphqlSchemaFieldFactory::roleToMap).toList());

      // add settings for the schema
      result.put(SETTINGS, mapSettingsToGraphql(schema.getMetadata().getSettings()));

      // add name
      result.put(
          ID, schema.getMetadata().getName()); // todo, think if we want to switch to identifier
      result.put(NAME, schema.getMetadata().getName());
      result.put(LABEL, schema.getMetadata().getName());
      return result;
    };
  }

  private static DataFetcher<?> dropFetcher(Schema schema) {
    return dataFetchingEnvironment -> {
      StringBuilder message = new StringBuilder();
      schema
          .getDatabase()
          .tx(
              db -> {
                Schema s = db.getSchema(schema.getName());
                dropTables(s, dataFetchingEnvironment, message);
                dropMembers(s, dataFetchingEnvironment, message);
                dropMemberRoles(s, dataFetchingEnvironment, message);
                dropRoles(s, dataFetchingEnvironment, message);
                dropColumns(s, dataFetchingEnvironment, message);
                dropSettings(s, dataFetchingEnvironment, message);
                // this sync is a bit sad.
                ((SqlSchemaMetadata) schema.getMetadata())
                    .sync((SqlSchemaMetadata) s.getMetadata());
                db.getListener().onSchemaChange();
              });
      Map<String, String> result = new LinkedHashMap<>();
      result.put(DETAIL, message.toString());
      return result;
    };
  }

  private static DataFetcher<?> truncateFetcher(Schema schema, TaskService taskService) {
    return environment -> {
      List<String> tables = environment.getArgument(TABLES);
      boolean async = environment.getArgumentOrDefault(ASYNC, false);
      GraphqlApiMutationResult result =
          new GraphqlApiMutationResult(SUCCESS, "Truncated tables: " + String.join(", ", tables));

      if (async && GraphqlTransactionalMutationStrategy.isCombinedWithOtherMutations(environment)) {
        throw new GraphqlException("Async truncate cannot be combined with other mutations");
      }

      if (async) {
        Task task =
            new Task() {
              @Override
              public void run() {
                this.start();
                this.setDescription("Truncating table: " + String.join(", ", tables));
                try {
                  truncateTables(schema, tables);
                } catch (MolgenisException e) {
                  this.completeWithError(e.getMessage());
                  throw e;
                }
                this.setDescription("Completed truncating table");
                this.complete();
              }
            };
        task.setDescription("Truncating table");
        String id = taskService.submit(task);
        result.setTaskId(id);
      } else {
        Schema transcationalSchema =
            GraphqlTransactionalMutationStrategy.currentSchema(environment, schema);
        truncateTables(transcationalSchema, tables);
      }
      return result;
    };
  }

  private static void truncateTables(Schema schema, List<String> tables) {
    schema
        .getDatabase()
        .tx(
            db -> {
              Schema s = db.getSchema(schema.getName());
              if (tables != null) {
                for (String tableName : tables) {
                  Table table = s.getTable(tableName);
                  if (table == null) {
                    throw new GraphqlException("Truncate failed: table " + tableName + " unknown");
                  } else {
                    table.truncate();
                  }
                }
              }
            });
  }

  private static void dropColumns(
      Schema schema, DataFetchingEnvironment dataFetchingEnvironment, StringBuilder message) {
    List<Map<String, ?>> columns = dataFetchingEnvironment.getArgument(COLUMNS);
    if (columns != null) {
      for (Map<String, ?> col : columns) {
        schema
            .getMetadata()
            .getTableMetadata((String) col.get(TABLE))
            .dropColumn((String) col.get(COLUMN));
        message.append("Dropped column '" + col.get(TABLE) + "." + col.get(COLUMN) + "'\n");
      }
    }
  }

  private static void changeRoles(Schema schema, DataFetchingEnvironment dataFetchingEnvironment) {
    List<Map<String, Object>> roles = dataFetchingEnvironment.getArgument(ROLES);
    if (roles == null) {
      return;
    }
    for (Map<String, Object> roleMap : roles) {
      String roleName = (String) roleMap.get(NAME);
      if (schema.getRoleInfos().stream().noneMatch(r -> r.name().equals(roleName))) {
        schema.createRole(roleName);
      }
      List<Map<String, Object>> perms = (List<Map<String, Object>>) roleMap.get(PERMISSIONS);
      if (perms != null) {
        for (Map<String, Object> permMap : perms) {
          schema.grant(roleName, mapToTablePermission(permMap));
        }
      }
    }
  }

  private static TablePermission mapToTablePermission(Map<String, Object> permMap) {
    String table = (String) permMap.get(TABLE);
    Boolean select = (Boolean) permMap.get(SELECT);
    Boolean insert = (Boolean) permMap.get(INSERT);
    Boolean update = (Boolean) permMap.get(UPDATE);
    Boolean delete = (Boolean) permMap.get(DELETE);
    Boolean isRowLevel = (Boolean) permMap.get(IS_ROW_LEVEL);
    return new TablePermission(table)
        .select(select)
        .insert(insert)
        .update(update)
        .delete(delete)
        .rowLevel(isRowLevel);
  }

  private static void dropRoles(
      Schema schema, DataFetchingEnvironment dataFetchingEnvironment, StringBuilder message) {
    List<String> roles = dataFetchingEnvironment.getArgument(ROLES);
    if (roles == null) {
      return;
    }
    for (String roleName : roles) {
      schema.deleteRole(roleName);
      message.append("Dropped role '").append(roleName).append("'\n");
    }
  }

  private static void dropMemberRoles(
      Schema schema, DataFetchingEnvironment dataFetchingEnvironment, StringBuilder message) {
    List<Map<String, String>> memberRoles = dataFetchingEnvironment.getArgument(MEMBER_ROLES);
    if (memberRoles == null) {
      return;
    }
    for (Map<String, String> memberRole : memberRoles) {
      String email = memberRole.get(EMAIL);
      String role = memberRole.get(ROLE);
      if (email == null || role == null) {
        throw new GraphqlException("Drop member role failed: both email and role are required");
      }
      schema.removeMembers(new Member(new Username(email), role));
      message
          .append("Dropped member '")
          .append(email)
          .append("' from role '")
          .append(role)
          .append("'\n");
    }
  }

  private static void dropMembers(
      Schema schema, DataFetchingEnvironment dataFetchingEnvironment, StringBuilder message) {
    List<String> members = dataFetchingEnvironment.getArgument(MEMBERS);
    if (members != null) {
      for (String name : members) {
        schema.removeMember(new Username(name));
        message.append("Dropped member '" + name + "'\n");
      }
    }
  }

  private static void dropSettings(
      Schema schema, DataFetchingEnvironment dataFetchingEnvironment, StringBuilder message) {
    List<Map<String, String>> settings = dataFetchingEnvironment.getArgument(SETTINGS);
    if (settings != null) {
      for (Map<String, String> setting : settings) {
        if (setting.get(TABLE_ID) != null) {
          Table table = schema.getTableById(setting.get(TABLE_ID));
          if (table == null) {
            throw new MolgenisException(
                "Cannot remove setting because table " + setting.get(TABLE + " does not exist"));
          }
          table.getMetadata().removeSetting(setting.get("key"));
          message.append("Removed table setting '" + setting.get("key") + "'\n");
        } else {
          schema.getMetadata().removeSetting(setting.get("key"));
          message.append("Removed schema setting '" + setting.get("key") + "'\n");
        }
      }
    }
  }

  private static void dropTables(
      Schema schema, DataFetchingEnvironment dataFetchingEnvironment, StringBuilder message) {
    List<String> tables = dataFetchingEnvironment.getArgument(TABLES);
    if (tables != null) {
      Map<String, List<TableMetadata>> dropTogether = groupWithListedRoot(schema, tables);
      for (String tableName : tables) {
        if (dropTogether.containsKey(tableName)) {
          dropInOneMigration(schema, dropTogether.get(tableName));
        }
        message.append("Dropped table '" + tableName + "'\n");
      }
    }
  }

  /** A subclass or module that holds rows can only go together with its root table. */
  private static Map<String, List<TableMetadata>> groupWithListedRoot(
      Schema schema, List<String> tableNames) {
    Map<String, List<TableMetadata>> groups = new HashMap<>();
    for (String tableName : tableNames) {
      TableMetadata table = schema.getMetadata().getTableMetadata(tableName);
      if (table == null) {
        throw new MolgenisException("Cannot drop table '" + tableName + "': table does not exist");
      }
      TableMetadata root = table.getRootTable();
      boolean rootIsListed =
          root.getSchemaName().equals(table.getSchemaName())
              && tableNames.contains(root.getTableName());
      groups
          .computeIfAbsent(rootIsListed ? root.getTableName() : tableName, k -> new ArrayList<>())
          .add(table);
    }
    return groups;
  }

  private static void dropInOneMigration(Schema schema, List<TableMetadata> tables) {
    SchemaMetadata change = new SchemaMetadata();
    for (TableMetadata table : tables) {
      TableMetadata dropped = new TableMetadata(table.getTableName());
      dropped.setInheritNames(table.getInheritNames());
      dropped.drop();
      change.create(dropped);
    }
    schema.migrate(change);
  }

  public GraphQLFieldDefinition.Builder schemaQuery(Schema schema) {
    GraphQLObjectType.Builder builder =
        new GraphQLObjectType.Builder()
            .name("MolgenisSchema")
            .field(GraphQLFieldDefinition.newFieldDefinition().name(ID).type(Scalars.GraphQLString))
            .field(
                GraphQLFieldDefinition.newFieldDefinition().name(NAME).type(Scalars.GraphQLString))
            .field(
                GraphQLFieldDefinition.newFieldDefinition().name(LABEL).type(Scalars.GraphQLString))
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name(TABLES)
                    .type(GraphQLList.list(outputTableType)))
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name(SETTINGS)
                    .type(GraphQLList.list(outputSettingsType)))
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name(ROLES)
                    .type(GraphQLList.list(outputRolesType)));

    if (PermissionEvaluator.canManage(schema)) {
      builder.field(
          GraphQLFieldDefinition.newFieldDefinition()
              .name(MEMBERS)
              .type(GraphQLList.list(outputMembersMetadataType)));
    }

    return GraphQLFieldDefinition.newFieldDefinition()
        .name("_schema")
        .type(builder)
        .dataFetcher(queryFetcher(schema));
  }

  public GraphQLFieldDefinition.Builder changeLogQuery(Schema schema) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("_changes")
        .type(GraphQLList.list(changesMetadataType))
        .dataFetcher(
            dataFetchingEnvironment -> {
              int limit = dataFetchingEnvironment.getArgumentOrDefault("limit", 100);
              int offset = dataFetchingEnvironment.getArgumentOrDefault("offset", 0);
              return schema.getChanges(limit, offset);
            })
        .argument(GraphQLArgument.newArgument().name(LIMIT).type(Scalars.GraphQLInt))
        .argument(GraphQLArgument.newArgument().name(OFFSET).type(Scalars.GraphQLInt));
  }

  public GraphQLFieldDefinition.Builder changeLogCountQuery(Schema schema) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("_changesCount")
        .type(Scalars.GraphQLInt)
        .dataFetcher(dataFetchingEnvironment -> schema.getChangesCount());
  }

  public GraphQLFieldDefinition.Builder settingsQuery(Schema schema) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("_settings")
        .argument(
            GraphQLArgument.newArgument().name(KEYS).type(GraphQLList.list(Scalars.GraphQLString)))
        .type(GraphQLList.list(outputSettingsType))
        .dataFetcher(
            dataFetchingEnvironment -> {
              final List<String> selectedKeys =
                  dataFetchingEnvironment.getArgumentOrDefault(KEYS, new ArrayList<>());
              final boolean includePages =
                  selectedKeys.stream().anyMatch(selectedKey -> selectedKey.startsWith("page."));

              return Stream.concat(
                      schema.getMetadata().getSettings().entrySet().stream()
                          .filter(
                              setting ->
                                  selectedKeys.isEmpty()
                                      || selectedKeys.contains(setting.getKey())
                                      || (includePages && setting.getKey().startsWith("page.")))
                          .map(entry -> Map.of("key", entry.getKey(), VALUE, entry.getValue())),
                      Stream.of(
                          Map.of(
                              "key",
                              IS_OIDC_ENABLED,
                              VALUE,
                              String.valueOf(schema.getDatabase().isOidcEnabled()))))
                  .toList();
            });
  }

  public GraphQLFieldDefinition changeMutation(Schema schema) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("change")
        .type(typeForMutationResult)
        .dataFetcher(changeFetcher(schema))
        .argument(
            GraphQLArgument.newArgument()
                .name(TABLES)
                .type(GraphQLList.list(inputTableMetadataType)))
        .argument(
            GraphQLArgument.newArgument()
                .name(MEMBERS)
                .type(GraphQLList.list(inputMembersMetadataType)))
        .argument(
            GraphQLArgument.newArgument()
                .name(SETTINGS)
                .type(GraphQLList.list(inputSettingsMetadataType)))
        .argument(
            GraphQLArgument.newArgument()
                .name(COLUMNS)
                .type(GraphQLList.list(inputColumnMetadataType)))
        .argument(GraphQLArgument.newArgument().name(ROLES).type(GraphQLList.list(inputRoleType)))
        .build();
  }

  private DataFetcher<?> changeFetcher(Schema schema) {
    return dataFetchingEnvironment -> {
      schema
          .getDatabase()
          .tx(
              db -> {
                try {
                  Schema s = db.getSchema(schema.getName());
                  changeTables(s, dataFetchingEnvironment);
                  changeRoles(s, dataFetchingEnvironment);
                  changeMembers(s, dataFetchingEnvironment);
                  changeColumns(s, dataFetchingEnvironment);
                  changeSettings(s, dataFetchingEnvironment);
                  // this sync is a bit sad.
                  ((SqlSchemaMetadata) schema.getMetadata())
                      .sync((SqlSchemaMetadata) s.getMetadata());
                  db.getListener().onSchemaChange();
                } catch (IOException e) {
                  throw new GraphqlException("Save metadata failed", e);
                }
              });
      return new GraphqlApiMutationResult(SUCCESS, "Meta update success");
    };
  }

  private void changeColumns(Schema schema, DataFetchingEnvironment dataFetchingEnvironment)
      throws IOException {
    List<Map<String, String>> columns = dataFetchingEnvironment.getArgument(COLUMNS);
    if (columns != null) {
      for (Map<String, String> c : columns) {
        String tableName = c.get(TABLE);
        TableMetadata tm = schema.getMetadata().getTableMetadata(tableName);
        if (tm == null) {
          throw new GraphqlException("Table '" + tableName + "' not found");
        }
        String json = JsonUtil.getWriter().writeValueAsString(c);
        Column column = JsonUtil.jsonToColumn(json);
        if (column.getOldName() != null) {
          tm.alterColumn(column.getOldName(), column);
        } else {
          tm.add(column);
        }
      }
    }
  }

  private void changeMembers(Schema schema, DataFetchingEnvironment dataFetchingEnvironment) {
    // members
    List<Map<String, String>> members = dataFetchingEnvironment.getArgument(MEMBERS);
    if (members != null) {
      for (Map<String, String> m : members) {
        schema.addMember(new Username(m.get(EMAIL)), m.get(ROLE));
      }
    }
  }

  private void changeTables(Schema schema, DataFetchingEnvironment dataFetchingEnvironment)
      throws IOException {
    Object tables = dataFetchingEnvironment.getArgument(TABLES);
    // tables
    if (tables != null) {
      Map<String, ?> tableMap = Map.of("tables", tables);
      String json = JsonUtil.getWriter().writeValueAsString(tableMap);
      SchemaMetadata otherSchema = jsonToSchema(json);
      schema.migrate(otherSchema);
    }
  }

  private void changeSettings(Schema schema, DataFetchingEnvironment dataFetchingEnvironment) {
    List<Map<String, String>> settings = dataFetchingEnvironment.getArgument(SETTINGS);
    if (settings != null) {
      settings.forEach(
          entry -> {
            if (entry.get(TABLE_ID) != null) {
              Table table = schema.getTableById(entry.get(TABLE_ID));
              if (table == null) {
                throw new MolgenisException(
                    "changeSettings failed: Table with id="
                        + entry.get(TABLE_ID)
                        + " cannot be found");
              }
              table.getMetadata().setSetting(entry.get(KEY), entry.get(VALUE));
            } else {
              schema.getMetadata().setSetting(entry.get(KEY), entry.get(VALUE));
            }
          });
    }
  }

  private Map<String, String> convertKeyValueListToMap(List<Map<String, String>> keyValueList) {
    Map<String, String> keyValueMap = new LinkedHashMap<>();
    if (keyValueList != null) {
      keyValueList.forEach(
          entry -> {
            keyValueMap.put(entry.get(KEY), entry.get(VALUE));
          });
    }
    return keyValueMap;
  }

  public GraphQLFieldDefinition dropMutation(Schema schema) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("drop")
        .type(typeForMutationResult)
        .dataFetcher(dropFetcher(schema))
        .argument(
            GraphQLArgument.newArgument()
                .name(TABLES)
                .type(GraphQLList.list(Scalars.GraphQLString)))
        .argument(
            GraphQLArgument.newArgument()
                .name(MEMBERS)
                .type(GraphQLList.list(Scalars.GraphQLString)))
        .argument(
            GraphQLArgument.newArgument()
                .name(MEMBER_ROLES)
                .type(GraphQLList.list(inputMembersMetadataType)))
        .argument(
            GraphQLArgument.newArgument().name(COLUMNS).type(GraphQLList.list(inputDropColumnType)))
        .argument(
            GraphQLArgument.newArgument()
                .name(SETTINGS)
                .type(GraphQLList.list(inputDropSettingType)))
        .argument(
            GraphQLArgument.newArgument().name(ROLES).type(GraphQLList.list(Scalars.GraphQLString)))
        .build();
  }

  public GraphQLFieldDefinition.Builder truncateMutation(Schema schema, TaskService taskService) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name(TRUNCATE)
        .dataFetcher(truncateFetcher(schema, taskService))
        .type(typeForMutationResult)
        .argument(
            GraphQLArgument.newArgument()
                .name(TABLES)
                .type(GraphQLList.list(Scalars.GraphQLString)))
        .argument(GraphQLArgument.newArgument().name(ASYNC).type(Scalars.GraphQLBoolean));
  }

  public GraphQLFieldDefinition schemaReportsField(Schema schema) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("_reports")
        .type(
            GraphQLObjectType.newObject()
                .name("MolgenisSqlQuery")
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(DATA)
                        .type(Scalars.GraphQLString))
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(COUNT)
                        .type(Scalars.GraphQLInt)))
        .argument(GraphQLArgument.newArgument().name(ID).type(Scalars.GraphQLString))
        .argument(
            GraphQLArgument.newArgument()
                .name(PARAMETERS)
                .type(GraphQLList.list(inputSettingsMetadataType)))
        .argument(GraphQLArgument.newArgument().name(LIMIT).type(Scalars.GraphQLInt))
        .argument(GraphQLArgument.newArgument().name(OFFSET).type(Scalars.GraphQLInt))
        .dataFetcher(
            dataFetchingEnvironment -> {
              Map<String, Object> result = new LinkedHashMap<>();
              final String id = dataFetchingEnvironment.getArgument(ID);
              Integer offset = dataFetchingEnvironment.getArgumentOrDefault(OFFSET, 0);
              Integer limit = dataFetchingEnvironment.getArgumentOrDefault(LIMIT, 10);
              Map<String, String> parameters =
                  convertKeyValueListToMap(dataFetchingEnvironment.getArgument(PARAMETERS));
              result.put(DATA, getReportAsJson(id, schema, parameters, limit, offset));
              result.put(COUNT, getReportCount(id, schema, parameters));
              return result;
            })
        .build();
  }
}
