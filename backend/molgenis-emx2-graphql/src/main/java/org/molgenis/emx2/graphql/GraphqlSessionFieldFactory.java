package org.molgenis.emx2.graphql;

import static org.molgenis.emx2.Constants.ANONYMOUS_USER;
import static org.molgenis.emx2.Constants.SETTINGS;
import static org.molgenis.emx2.graphql.GraphqlAdminFieldFactory.mapSettingsToGraphql;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.Status.FAILED;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.Status.SUCCESS;
import static org.molgenis.emx2.graphql.GraphqlApiMutationResult.typeForMutationResult;
import static org.molgenis.emx2.graphql.GraphqlConstants.*;
import static org.molgenis.emx2.graphql.GraphqlSchemaFieldFactory.outputSettingsType;
import static org.molgenis.emx2.utils.TypeUtils.convertToPascalCase;

import graphql.Scalars;
import graphql.schema.GraphQLArgument;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLList;
import graphql.schema.GraphQLObjectType;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.molgenis.emx2.*;
import org.molgenis.emx2.signin.RateLimit;
import org.molgenis.emx2.signin.SigninDataFetcher;
import org.molgenis.emx2.sql.JWTgenerator;

public class GraphqlSessionFieldFactory {

  static final GraphQLObjectType outputTablePermissionsType =
      GraphQLObjectType.newObject()
          .name("MolgenisTablePermission")
          .field(GraphQLFieldDefinition.newFieldDefinition().name(NAME).type(Scalars.GraphQLString))
          .field(GraphQLFieldDefinition.newFieldDefinition().name(ID).type(Scalars.GraphQLString))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(CAN_VIEW)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(CAN_INSERT)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(CAN_UPDATE)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(CAN_DELETE)
                  .type(Scalars.GraphQLBoolean))
          .field(
              GraphQLFieldDefinition.newFieldDefinition()
                  .name(IS_ROW_LEVEL)
                  .type(Scalars.GraphQLBoolean))
          .build();

  public GraphQLFieldDefinition signoutField(Database database) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("signout")
        .type(typeForMutationResult)
        .dataFetcher(
            dataFetchingEnvironment -> {
              GraphqlSessionHandlerInterface sessionHandler =
                  dataFetchingEnvironment
                      .getGraphQlContext()
                      .get(GraphqlSessionHandlerInterface.class);
              sessionHandler.destroySession();
              return new GraphqlApiMutationResult(
                  GraphqlApiMutationResult.Status.SUCCESS,
                  "User '%s' has signed out",
                  database.getActiveUsername());
            })
        .build();
  }

  public GraphQLFieldDefinition signupField(Database database) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("signup")
        .type(typeForMutationResult)
        .argument(GraphQLArgument.newArgument().name(EMAIL).type(Scalars.GraphQLString))
        .argument(GraphQLArgument.newArgument().name(PASSWORD).type(Scalars.GraphQLString))
        .dataFetcher(
            dataFetchingEnvironment -> {
              String email = dataFetchingEnvironment.getArgument(EMAIL);
              if (email == null || email.isBlank()) {
                return new GraphqlApiMutationResult(FAILED, "No email provided");
              }

              Username userName = new Username(email);
              String passWord = dataFetchingEnvironment.getArgument(PASSWORD);
              if (passWord == null) {
                return new GraphqlApiMutationResult(FAILED, "Password cannot be not null");
              }
              if (passWord.length() < 8) {
                return new GraphqlApiMutationResult(FAILED, "Password too short");
              }
              if (database.hasUser(userName)) {
                return new GraphqlApiMutationResult(FAILED, "Email already exists");
              }
              database.tx(
                  db -> {
                    // uplift permissions
                    Username activeUser = db.getActiveUsername();
                    try {
                      db.becomeAdmin();
                      db.addUser(userName);
                      db.setUserPassword(userName, passWord);
                    } finally {
                      // always lift down again
                      db.setActiveUser(activeUser);
                    }
                  });
              return new GraphqlApiMutationResult(
                  GraphqlApiMutationResult.Status.SUCCESS, "User '%s' added", userName);
            })
        .build();
  }

  public GraphQLFieldDefinition signinField(Database database) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("signin")
        .type(GraphqlApiMutationResultWithToken.typeForSignResult)
        .argument(GraphQLArgument.newArgument().name(EMAIL).type(Scalars.GraphQLString))
        .argument(GraphQLArgument.newArgument().name(PASSWORD).type(Scalars.GraphQLString))
        .dataFetcher(new SigninDataFetcher(database))
        .build();
  }

  public GraphQLFieldDefinition sessionQueryField(Database database, Schema schema) {
    return GraphQLFieldDefinition.newFieldDefinition()
        .name("_session")
        .type(
            GraphQLObjectType.newObject()
                .name("MolgenisSession")
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(EMAIL)
                        .type(Scalars.GraphQLString))
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(ADMIN)
                        .type(Scalars.GraphQLBoolean))
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(ROLES)
                        .type(GraphQLList.list(Scalars.GraphQLString)))
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(TABLE_PERMISSIONS)
                        .type(GraphQLList.list(outputTablePermissionsType)))
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(SCHEMAS)
                        .type(GraphQLList.list(Scalars.GraphQLString)))
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(SETTINGS)
                        .type(GraphQLList.list(outputSettingsType)))
                .field(
                    GraphQLFieldDefinition.newFieldDefinition()
                        .name(TOKEN)
                        .type(Scalars.GraphQLString)))
        .dataFetcher(
            dataFetchingEnvironment -> {
              Map<String, Object> result = new LinkedHashMap<>();
              result.put(EMAIL, database.getActiveUsername().value());
              result.put(ADMIN, database.isAdmin());
              if (schema != null) {
                result.put(ROLES, schema.getInheritedRolesForActiveUser());
                result.put(TABLE_PERMISSIONS, buildTablePermissions(schema));
              }
              result.put(SCHEMAS, database.getSchemaNames());
              User user = database.getUser(database.getActiveUsername());
              result.put(
                  SETTINGS, user != null ? mapSettingsToGraphql(user.getSettings()) : Map.of());
              result.put(
                  TOKEN, JWTgenerator.createTemporaryToken(database, database.getActiveUsername()));
              return result;
            })
        .build();
  }

  private static List<Map<String, Object>> buildTablePermissions(Schema schema) {
    return schema.getPermissionsForActiveUser().stream()
        .map(
            p ->
                Map.<String, Object>of(
                    ID, convertToPascalCase(p.table()),
                    NAME, p.table(),
                    CAN_VIEW, p.hasSelect(),
                    CAN_INSERT, p.hasInsert(),
                    CAN_UPDATE, p.hasUpdate(),
                    CAN_DELETE, p.hasDelete(),
                    IS_ROW_LEVEL, p.hasRowLevel()))
        .toList();
  }

  public GraphQLFieldDefinition createTokenField(Database database) {
    GraphQLFieldDefinition.Builder builder =
        GraphQLFieldDefinition.newFieldDefinition()
            .name("createToken")
            .type(GraphqlApiMutationResultWithToken.typeForSignResult);
    builder.argument(GraphQLArgument.newArgument().name(EMAIL).type(Scalars.GraphQLString));
    return builder
        .argument(GraphQLArgument.newArgument().name(TOKEN_NAME).type(Scalars.GraphQLString))
        .dataFetcher(
            dataFetchingEnvironment -> {
              String tokenId = dataFetchingEnvironment.getArgument(TOKEN_NAME);
              String email = dataFetchingEnvironment.getArgument(EMAIL);
              if (email == null || email.isBlank()) {
                return new GraphqlApiMutationResult(FAILED, "No email provided");
              }

              Username userName = new Username(email);
              if (!database.isAdmin() && !userName.equals(database.getActiveUsername())) {
                throw new MolgenisException(
                    "Create token failed: Only admins can create tokens for other users");
              }
              return new GraphqlApiMutationResultWithToken(
                  GraphqlApiMutationResult.Status.SUCCESS,
                  JWTgenerator.createNamedTokenForUser(database, userName, tokenId),
                  "Token '%s' created for user '%s'",
                  tokenId,
                  userName);
            })
        .build();
  }

  public GraphQLFieldDefinition changePasswordField(Database database) {
    GraphQLFieldDefinition.Builder builder =
        GraphQLFieldDefinition.newFieldDefinition()
            .name("changePassword")
            .type(typeForMutationResult);
    if (database.isAdmin()) {
      builder.argument(GraphQLArgument.newArgument().name(EMAIL).type(Scalars.GraphQLString));
    }

    return builder
        .argument(GraphQLArgument.newArgument().name(OLD_PASSWORD).type(Scalars.GraphQLString))
        .argument(GraphQLArgument.newArgument().name(PASSWORD).type(Scalars.GraphQLString))
        .dataFetcher(
            dataFetchingEnvironment -> {
              String password = dataFetchingEnvironment.getArgument(PASSWORD);
              String oldPassword = dataFetchingEnvironment.getArgument(OLD_PASSWORD);
              Username activeUser = database.getActiveUsername();

              String email = dataFetchingEnvironment.getArgument(EMAIL);
              Username username = (email == null) ? activeUser : new Username(email);

              if (username == null || ANONYMOUS_USER.equals(username)) {
                return new GraphqlApiMutationResult(
                    FAILED, "Password not changed: you must be signed in");
              }

              if (username.equals(activeUser)) {
                GraphqlApiMutationResult failure =
                    verifyOldPassword(database, username, oldPassword);

                if (failure != null) {
                  return failure;
                }
              }

              if (password == null || password.isEmpty()) {
                return new GraphqlApiMutationResult(FAILED, "Password not changed: empty");
              }

              database.setUserPassword(username, password);
              return new GraphqlApiMutationResult(SUCCESS, "Password changed");
            })
        .build();
  }

  private static GraphqlApiMutationResult verifyOldPassword(
      Database database, Username username, String oldPassword) {
    if (oldPassword == null || oldPassword.isEmpty()) {
      return new GraphqlApiMutationResult(
          FAILED, "Password not changed: current password is required");
    }
    // share the sign-in rate limit so a hijacked session cannot brute force the password here
    RateLimit rateLimit = RateLimit.getInstance();
    Optional<Instant> blockedUntil = rateLimit.getRateLimit(username);
    if (blockedUntil.isPresent()) {
      rateLimit.onBlocked();
      return new GraphqlApiMutationResult(
          FAILED,
          "Password not changed: too many attempts, try again after %s",
          blockedUntil.get().truncatedTo(ChronoUnit.SECONDS));
    }
    if (!database.checkUserPassword(username, oldPassword)) {
      rateLimit.onFailure(username);
      return new GraphqlApiMutationResult(
          FAILED, "Password not changed: current password is incorrect");
    }
    rateLimit.onSuccess(username);
    return null;
  }
}
