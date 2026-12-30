package org.molgenis.emx2.web.settings;

import static org.molgenis.emx2.web.Constants.ACCEPT_YAML;
import static org.molgenis.emx2.web.MolgenisWebservice.SCHEMA;
import static org.molgenis.emx2.web.MolgenisWebservice.getSchema;
import static org.molgenis.emx2.web.MolgenisWebservice.sanitize;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.NotFoundResponse;
import java.util.Map;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.SchemaMetadata;

public final class SettingsApi {

  private static final String DOCUMENT_SETTING = "mg_settings_document";
  private static final String DEFINITION_SETTING = "mg_settings_definition";
  private static final ObjectMapper MAPPER = new ObjectMapper();

  private SettingsApi() {}

  public static void create(Javalin app) {
    final String path = "/{schema}/api/settings";
    app.get(path + "/json", SettingsApi::getJson);
    app.put(path + "/json", SettingsApi::putJson);
    app.get(path + "/yaml", SettingsApi::getYaml);
    app.put(path + "/yaml", SettingsApi::putYaml);
    app.get(path + "/definition", SettingsApi::getDefinition);
    app.get(path + "/definition/custom", SettingsApi::getCustomDefinition);
    app.put(path + "/definition/custom", SettingsApi::putCustomDefinition);
    app.get(path + "/jsonschema", SettingsApi::getJsonSchema);
    app.exception(
        SettingsException.class,
        (e, ctx) -> {
          ctx.status(400);
          json(ctx, Map.of("errors", e.getErrors()));
        });
  }

  private static void getJson(Context ctx) {
    json(ctx, SettingsDocument.toJson(stored(opened(ctx), DOCUMENT_SETTING)));
  }

  private static void putJson(Context ctx) {
    Schema schema = managed(ctx);
    store(schema, DOCUMENT_SETTING, SettingsDocument.fromJson(definition(schema), ctx.body()));
    getJson(ctx);
  }

  private static void getYaml(Context ctx) {
    Schema schema = opened(ctx);
    yaml(ctx, SettingsDocument.toYaml(definition(schema), stored(schema, DOCUMENT_SETTING)));
  }

  private static void putYaml(Context ctx) {
    Schema schema = managed(ctx);
    store(schema, DOCUMENT_SETTING, SettingsDocument.fromYaml(definition(schema), ctx.body()));
    getYaml(ctx);
  }

  private static void getDefinition(Context ctx) {
    Schema schema = opened(ctx);
    json(ctx, DefinitionViews.tableMetadata(definition(schema), schema.getName()));
  }

  private static void getJsonSchema(Context ctx) {
    json(ctx, DefinitionViews.jsonSchema(definition(opened(ctx))));
  }

  private static void getCustomDefinition(Context ctx) {
    yaml(ctx, SettingsDocument.definitionToYaml(stored(managed(ctx), DEFINITION_SETTING)));
  }

  private static void putCustomDefinition(Context ctx) {
    Schema schema = managed(ctx);
    String definition =
        SettingsDocument.changeDefinition(ctx.body(), stored(schema, DOCUMENT_SETTING));
    store(schema, DEFINITION_SETTING, definition);
    getCustomDefinition(ctx);
  }

  private static Schema opened(Context ctx) {
    Schema schema = getSchema(ctx);
    if (schema == null) {
      throw new NotFoundResponse(
          "Schema '"
              + sanitize(ctx.pathParam(SCHEMA))
              + "' unknown. Might you need to sign in or ask permission?");
    }
    return schema;
  }

  private static Schema managed(Context ctx) {
    Schema schema = opened(ctx);
    if (!PermissionEvaluator.canManage(schema)) {
      throw new MolgenisException("Schema not found or insufficient access");
    }
    return schema;
  }

  private static Definition definition(Schema schema) {
    return SettingsDocument.definition(stored(schema, DEFINITION_SETTING));
  }

  private static String stored(Schema schema, String key) {
    return schema.getMetadata().findSettingValue(key).orElse("");
  }

  private static void store(Schema schema, String key, String value) {
    // only a commit clears the caches of other users, so the change must sit inside the transaction
    schema
        .getDatabase()
        .tx(
            db -> {
              SchemaMetadata metadata = db.getSchema(schema.getName()).getMetadata();
              // an empty setting value breaks the settings query, so remove it instead
              if (value.isEmpty()) {
                metadata.removeSetting(key);
              } else {
                metadata.setSetting(key, value);
              }
            });
  }

  private static void json(Context ctx, Object body) {
    try {
      ctx.contentType("application/json");
      ctx.result(MAPPER.writeValueAsString(body));
    } catch (JsonProcessingException e) {
      throw new MolgenisException("Cannot write JSON", e);
    }
  }

  private static void yaml(Context ctx, String body) {
    ctx.contentType(ACCEPT_YAML);
    ctx.result(body);
  }
}
