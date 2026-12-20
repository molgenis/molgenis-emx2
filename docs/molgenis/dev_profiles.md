# Application profiles

Profiles are a quick way to define new databases by selecting existing tables and columns from a shared data model.
They are defined as simple YAML files found in the [profiles](https://github.com/molgenis/molgenis-emx2/tree/master/data/_profiles) folder.

Profiles currently make use of a number of available resources that are packaged with EMX2.
These resources include data models, ontologies, demodata and settings.
For more details on how to use these resources, see the Resources section below.

Profiles use specific YAML field names as its options.
For more details on how to use these options, see the Options section below.

## Resources

Profiles are automatically applied to the shared data models present in [models](https://github.com/molgenis/molgenis-emx2/tree/master/data/_models).
Profile tags from your profile are matched against the tags present in these models.
Whenever selected columns refer to ontologies, these are automatically drawn from the [ontologies](https://github.com/molgenis/molgenis-emx2/tree/master/data/_ontologies) folder.

It is optional to specify a set of demonstration or specific application data for your profile from the [demodata](https://github.com/molgenis/molgenis-emx2/tree/master/data/_demodata) folder.
These data are loaded when the option to load demo data is selected when creating a new database from a template in EMX2.
The file names within this folder must match your table names in order to be imported.
The current preferred format is CSV because this enables version control of any updates.
These data may or may not fit the model resulting from your profile, and are simply loaded by 'best effort'.

For advanced users, settings files may be added to your profile to specify menu structure, user rights, and more.
These are loaded from [settings](https://github.com/molgenis/molgenis-emx2/tree/master/data/_settings).

## Options

The most common options for profiles are:

| Option      | Description                                                                                                                                                                     |
|-------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| name        | Short name of this profile.                                                                                                                                                     |
| description | Longer description of this profile.                                                                                                                                             |
| profileTags | Tags that should match tagged tables or columns in the shared data model. Use comma to add multiple, e.g. "DCAT, RD3".                                                          |
| demoData    | Folder with demonstration (i.e. example) data sets of specific application data. Use comma to add multiple, "_demodata/folder1, otherdata/folder2".                             |
| settings    | Folder with settings files such as molgenis_settings.csv ,molgenis_members.csv or molgenis_roles.csv. Use comma to add multiple, "mysettings1.csv, folder1/othersettings2.csv". |

In addition, more specialized options can be used:

| Option                       | Description                                                                                                                                                                                                                                                                                                                                                                                                                                          |
|------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| setViewPermission            | Apply view permissions to specified user or role to the imported schema.                                                                                                                                                                                                                                                                                                                                                                             |
| setEditPermission            | Apply editor permissions to specified user or role to the imported schema.                                                                                                                                                                                                                                                                                                                                                                           |
| ontologiesToFixedSchema      | Load any ontologies into a separate schema with the specified name.                                                                                                                                                                                                                                                                                                                                                                                  |
| setFixedSchemaViewPermission | Apply view permissions to specified user or role to the the schema specified by ontologiesToFixedSchema.                                                                                                                                                                                                                                                                                                                                             |
| setFixedSchemaEditPermission | Apply editor permissions to specified user or role to the the schema specified by ontologiesToFixedSchema.                                                                                                                                                                                                                                                                                                                                           |
| firstCreateSchemasIfMissing  | Before creating the schema and ontologies specified by this profile, import one more more other profiles first. Required 3 additional properties to be provided: name, profile and importDemoData. Name specified the name under which the other profile should be imported. Profile points to the profile YAML file. Lastly, importDemoData is either true or false and specified whether the demo data for this profile should be imported or not. |
| additionalFixedSchemaModel | If `ontologiesToFixedSchema` is defined, you can expand the schema by setting the path to the directory that contains the EMX2 file to import. This allows you to added new tables, extend existing ones, or update the metadata. It is recommend to store the model at `data/_models/specific/<dirname>`. In the yaml profile, add the line: `additionalFixedSchemaModel:...` and the path should be formated as `_models/specific/...`  |
| omitOntologyTags             | Tags of ontology terms that this profile does not load, e.g. `RNA, lrGS`. Use comma to add multiple. A tag matches one whole tag, and case matters. A term is left out when it has one of the tags, also next to other tags. All terms below an omitted term are left out too. The import fails if no term in any file in `data/_ontologies` has the tag, so you find a misspelled tag before the import creates a schema. |

### Omit ontology terms

Use `omitOntologyTags` when a project must offer only some ontology terms, for example on its staging server.
Data managers then find only the loaded terms in forms, CSV upload and the API.
A row that refers to an omitted term fails to save, because the term does not exist.

The tags of a term are in the `tags` column of its file in `data/_ontologies`.
A load never removes a term. If a later profile omits fewer terms, it adds the missing terms to the same ontology schema.
The limits are:

- A profile under `firstCreateSchemasIfMissing` loads by its own options, not by the options of the profile that creates it. If that profile omits nothing and loads into the same ontology schema, the ontologies it uses hold all their terms, also for your profile. To prevent this, give that step its own profile with the same `omitOntologyTags`.
- Terms that are already on the server stay.
- Demo data must not refer to an omitted term, and neither may another file in `data/_ontologies`. For example, `Organisations.csv` refers to `Countries`. Otherwise the import fails after it created the schema.
- A required column cannot be filled when the profile omits every term of its ontology. For example, all `Resource types` have the tag `collection`.

## Complete example

This example profile contains all currently supported options:

```yaml
---
name: SharedStaging
description: "This schema contains communal tables that can be altered by all users."
profileTags:  SharedStaging,
              GDI T8.2 union,
              DCAT,
              RD3,
              FAIR Genomes,
              Beacon v2
demoData: _demodata/applications/datacatalogue_sharedstaging
settings: _settings/datacatalogue_sharedstaging

# special options

setViewPermission: anonymous
setEditPermission: user

ontologiesToFixedSchema: CatalogueOntologies
setFixedSchemaViewPermission: anonymous
setFixedSchemaEditPermission: user
additionalFixedSchemaModel: _models/specific/ontologies
omitOntologyTags: RNA, lrGS

firstCreateSchemasIfMissing:
  - name: catalogue
    profile: _profiles/DataCatalogue.yaml
    importDemoData: true
  - name: SharedStaging
    profile: _profiles/SharedStaging.yaml
    importDemoData: true
```
