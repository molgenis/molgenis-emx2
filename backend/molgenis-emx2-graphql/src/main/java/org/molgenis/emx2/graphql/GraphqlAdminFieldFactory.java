package org.molgenis.emx2.graphql;

import static java.util.stream.Collectors.*;
import static org.molgenis.emx2.Constants.*;
import static org.molgenis.emx2.Constants.KEY;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.Status.FAILED;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.Status.SUCCESS;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.typeForMutationResult;
import static org.molgenis.emx2.graphql.GraphqlConstants.*;
import static org.molgenis.emx2.graphql.GraphqlConstants.ROLES;
import static org.molgenis.emx2.graphql.GraphqlSchemaFieldFactory.*;

import graphql.Scalars;
import graphql.schema.*;
import java.util.*;
import org.jetbrains.annotations.NotNull;
import org.molgenis.emx2.*;

public final class GraphqlAdminFieldFactory {
  private GraphqlAdminFieldFactory() {
    // hide constructor
  }

  private static final String UPDATE_USER = "updateUser";

  // Output types
  private static final GraphQLOutputType userType =
      GraphQLObjectType.newObject()
          .name("_AdminUserType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(EMAIL)
                  .type(Scalars.GraphQLString)
                  .build())
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(ENABLED)
                  .type(Scalars.GraphQLBoolean)
                  .build())
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(ADMIN)
                  .type(Scalars.GraphQLBoolean)
                  .build())
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SETTINGS)
                  .type(GraphQLList.list(outputSettingsType))
                  .build())
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(ROLES)
                  .type(GraphQLList.list(userRolesType))
                  .build())
          .build();

  private static final GraphQLOutputType customRoleType =
      GraphQLObjectType.newObject()
          .name("_AdminCustomRoleType")
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(SCHEMA_ID)
                  .type(Scalars.GraphQLString)
                  .build())
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(ROLE)
                  .type(Scalars.GraphQLString)
                  .build())
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(PERMISSIONS)
                  .type(GraphQLList.list(outputPermissionType))
                  .build())
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(USERS)
                  .type(GraphQLList.list(Scalars.GraphQLString))
                  .build())
          .build();

  // retrieve user list, user count
  public static GraphQLFieldDefinition queryAdminField(Database db) {
    String userCount = "userCount";
    GraphQLOutputType adminType =
        GraphQLObjectType.newObject()
            .name("MolgenisAdmin")
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name(USERS)
                    .argument(GraphQLArgument.newArgument().name(EMAIL).type(Scalars.GraphQLString))
                    .argument(GraphQLArgument.newArgument().name(LIMIT).type(Scalars.GraphQLInt))
                    .argument(GraphQLArgument.newArgument().name(OFFSET).type(Scalars.GraphQLInt))
                    .type(GraphQLList.list(userType))
                    .build())
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name(userCount)
                    .type(Scalars.GraphQLInt)
                    .build())
            .field(
                GraphQLFieldDefinition.newFieldDefinition()
                    .name(CUSTOM_ROLES)
                    .type(GraphQLList.list(customRoleType))
                    .build())
            .build();

    return GraphQLFieldDefinition.newFieldDefinition()
        .name("_admin")
        .dataFetcher(
            dataFetchingEnvironment -> {
              Map<String, Object> result = new LinkedHashMap<>();
              // check for parameters
              for (SelectedField selectedField :
                  dataFetchingEnvironment.getSelectionSet().getImmediateFields()) {
                if (USERS.equals(selectedField.getName())) {
                  result.put(USERS, getUsers(selectedField, db));
                }
                if (selectedField.getName().equals(userCount)) {
                  result.put(userCount, db.countUsers());
                }
                if (CUSTOM_ROLES.equals(selectedField.getName())) {
                  result.put(CUSTOM_ROLES, getCustomRoles(db));
                }
              }
              return result;
            })
        .type(adminType)
        .build();
  }

  private static List<Map<String, Object>> getCustomRoles(Database db) {
    Map<String, List<String>> usersPerRole =
        db.loadUserRoles().stream()
            .collect(
                groupingBy(
                    Member::getRole, mapping(member -> member.getUsername().value(), toList())));
    List<Map<String, Object>> result = new ArrayList<>();
    for (String schemaName : db.getSchemaNames()) {
      // null when the schema was dropped after its name was read
      Schema schema = db.getSchema(schemaName);
      List<Role> roles = schema == null ? List.of() : schema.getRoleInfos();
      for (Role role : roles) {
        if (role.isSystemRole()) {
          continue;
        }
        Map<String, Object> customRole = new LinkedHashMap<>();
        customRole.put(SCHEMA_ID, schemaName);
        customRole.put(ROLE, role.name());
        customRole.put(PERMISSIONS, permissionsToList(role));
        customRole.put(USERS, usersPerRole.getOrDefault(schemaName + "/" + role.name(), List.of()));
        result.add(customRole);
      }
    }
    return result;
  }

  private static Object getUsers(SelectedField selectedField, Database db) {
    Map<String, Object> args = selectedField.getArguments();
    int limit = args.containsKey(LIMIT) ? (int) args.get(LIMIT) : 0;
    int offset = args.containsKey(OFFSET) ? (int) args.get(OFFSET) : 0;
    Username username = null;

    String email = (String) args.get(EMAIL);
    if (email != null) {
      username = new Username(email);
    }

    List<Member> members = db.loadUserRoles();
    if (username != null) {
      return List.of(toGraphqlUser(db.getUser(username), members));
    } else {
      return db.getUsers(limit, offset).stream().map(user -> toGraphqlUser(user, members)).toList();
    }
  }

  public static GraphQLFieldDefinition removeUser(Database database) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("removeUser")
        .type(typeForMutationResult)
        .argument(GraphQLArgument.newArgument().name(EMAIL).type(Scalars.GraphQLString))
        .dataFetcher(
            dataFetchingEnvironment -> {
              String email = dataFetchingEnvironment.getArgument(EMAIL);
              if (email == null || email.isBlank()) {
                return new GraphqlApiMutationResult(FAILED, "No email provided");
              }

              Username username = new Username(email);
              database.removeUser(username);
              return new GraphqlApiMutationResult(SUCCESS, "User %s removed", username.value());
            })
        .build();
  }

  public static GraphQLFieldDefinition setEnabledUser(Database database) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("setEnabledUser")
        .type(typeForMutationResult)
        .argument(GraphQLArgument.newArgument().name(EMAIL).type(Scalars.GraphQLString))
        .argument(GraphQLArgument.newArgument().name(ENABLED).type(Scalars.GraphQLBoolean))
        .dataFetcher(
            dataFetchingEnvironment -> {
              String email = dataFetchingEnvironment.getArgument(EMAIL);
              if (email == null || email.isBlank()) {
                return new GraphqlApiMutationResult(FAILED, "No email provided");
              }

              Username username = new Username(email);
              boolean enabled = dataFetchingEnvironment.getArgument(ENABLED);
              database.setEnabledUser(username, enabled);
              return new GraphqlApiMutationResult(
                  SUCCESS, "User %s %s ", username, enabled ? "Enabled" : "Disabled");
            })
        .build();
  }

  private static Map<String, Object> toGraphqlUser(User user, List<Member> members) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put(EMAIL, user.getUsername().value());
    result.put(ENABLED, user.getEnabled());
    result.put(ADMIN, user.isAdmin());
    result.put(SETTINGS, mapSettingsToGraphql(user.getSettings()));

    List<Map<String, String>> roles = getRoles(user, members);
    result.put(ROLES, roles);
    return result;
  }

  private static List<Map<String, String>> getRoles(User user, List<Member> members) {
    return members.stream()
        .filter(member -> member.getUsername().equals(user.getUsername()))
        .map(GraphqlAdminFieldFactory::getUserRoleMap)
        .toList();
  }

  private static Map<String, String> getUserRoleMap(Member member) {
    String role = member.getRole();
    String[] parts = role.split("/");
    Map<String, String> roleMap = new HashMap<>();
    roleMap.put(SCHEMA_ID, parts[0]);
    roleMap.put(ROLE, parts[1]);
    return roleMap;
  }

  public static Object mapSettingsToGraphql(Map<String, String> settings) {
    return settings.entrySet().stream()
        .filter(entry -> !MOLGENIS_JWT_SHARED_SECRET.equals(entry.getKey()))
        .map(entry -> Map.of(KEY, entry.getKey(), VALUE, entry.getValue()))
        .toList();
  }

  public static GraphQLFieldDefinition updateUser(Database database) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name(UPDATE_USER)
        .type(typeForMutationResult)
        .argument(GraphQLArgument.newArgument().name(UPDATE_USER).type(updateUserType))
        .dataFetcher(
            dataFetchingEnvironment -> executeUpdateUser(database, dataFetchingEnvironment))
        .build();
  }

  @NotNull
  private static GraphqlApiMutationResult executeUpdateUser(
      Database database, DataFetchingEnvironment dataFetchingEnvironment) {
    Map<String, Object> updatedUser = dataFetchingEnvironment.getArgument(UPDATE_USER);
    String email = (String) updatedUser.get(EMAIL);
    if (email == null || email.isBlank()) {
      return new GraphqlApiMutationResult(FAILED, "No user provided");
    }

    Username userName = new Username(email);
    if (updatedUser.get(PASSWORD) != null && userName.equals(database.getActiveUsername())) {
      return new GraphqlApiMutationResult(
          FAILED,
          "User not updated: use changePassword with your current password to change your own password");
    }
    database.tx(
        db -> {
          String password = (String) updatedUser.get(PASSWORD);
          if (password != null) {
            db.setUserPassword(userName, password);
          }

          List<Map<String, String>> revokedRoles =
              (List<Map<String, String>>) updatedUser.get("revokedRoles");
          if (revokedRoles != null && revokedRoles.iterator().hasNext()) {
            db.revokeRoles(userName, revokedRoles);
          }

          List<Map<String, String>> roles = (List<Map<String, String>>) updatedUser.get(ROLES);
          if (roles != null && roles.iterator().hasNext()) {
            db.updateRoles(userName, roles);
          }

          Boolean enabled = (Boolean) updatedUser.get(ENABLED);
          if (enabled != null) {
            db.setEnabledUser(userName, enabled);
          }

          Boolean admin = (Boolean) updatedUser.get(ADMIN);
          if (admin != null) {
            db.setAdminUser(userName, admin);
          }
        });
    return new GraphqlApiMutationResult(SUCCESS, "User %s updated", userName);
  }

  private static final GraphQLInputObjectType inputUserRolesType =
      new GraphQLInputObjectType.Builder()
          .name("InputUserRolesType")
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(SCHEMA_ID)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(ROLE).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField().name(USER).type(Scalars.GraphQLString))
          .build();

  private static final GraphQLInputObjectType updateUserType =
      new GraphQLInputObjectType.Builder()
          .name("InputUpdateUser")
          .field(
              GraphQLInputObjectField.newInputObjectField().name(EMAIL).type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(PASSWORD)
                  .type(Scalars.GraphQLString))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(ENABLED)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(ADMIN)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name(ROLES)
                  .type(GraphQLList.list(inputUserRolesType)))
          .field(
              GraphQLInputObjectField.newInputObjectField()
                  .name("revokedRoles")
                  .type(GraphQLList.list(inputUserRolesType)))
          .build();
}
