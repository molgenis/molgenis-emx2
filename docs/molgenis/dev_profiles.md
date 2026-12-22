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

### Load ontology terms per profile

To give a profile only some terms of an ontology, add a `profiles` column to the file of that ontology in `data/_ontologies`.
Unlike in the model files, an empty cell is allowed.
Write the profile tags as a comma-separated list, for example `"DataCatalogueFlat,VAC4EU"`.

- An empty cell means every profile loads the term.
- A filled cell means a profile loads the term only if its `profileTags` hold one of the listed tags.
- A cell of names that start with `-`, for example `"-VAC4EU,-RWEStaging"`, means every profile loads the term except a profile whose `profileTags` hold one of the listed tags. A new profile therefore loads the term without a change to the file.
- A cell holds either only included names or only `-` names. A cell that mixes both fails the import with an error that names the ontology table and the term.
- A profile without `profileTags` loads every term.
- A term below a term that does not load does not load either, at any depth.

The import removes the `profiles` column before it loads the file, so the ontology table has no such column.
Data managers then find only the loaded terms in forms, CSV upload and the API.
A row that refers to a term that does not load fails to save, because the term does not exist.
For an example, see `Resource types.csv` and `data/_profiles/VAC4EU.yaml`.

The limits are:

- A load never removes a term. If a later profile loads more terms into the same ontology schema, it adds the missing terms. A profile that loads fewer terms removes nothing.
- Profiles that share an ontology schema share its terms. To keep the list of a profile short, give the profile its own `ontologiesToFixedSchema`, for example `VAC4EUOntologies`. The import then points the model references to `CatalogueOntologies` at that schema. Also set `additionalFixedSchemaModel: _models/specific/CatalogueOntologies`, because the model refers to the table `ROR organisations` in the ontology schema. That schema gets its own copy of every ontology the model uses.
- The catalogue app reads its filter options from `CatalogueOntologies`. In a schema with its own ontology schema, the filters therefore offer all terms, while forms offer only the loaded terms.
- A profile under `firstCreateSchemasIfMissing` loads by its own tags. If it loads into the same ontology schema, that schema holds the terms of both profiles.
- Demo data must not refer to a term that does not load, and neither may another file in `data/_ontologies`. For example, `ROR organisations.csv` refers to `Countries`. Otherwise the import fails after it created the schema.
- A required column cannot be filled when the profile loads no term of its ontology.
- When you add a catalogue profile, add its tag to each filled cell that must apply to it. Otherwise the profile loses those terms.
- The publication catalogue has the profile tag `DataCatalogueFlat`. Never leave it out: a cell of included names holds it, and a cell of `-` names does not hold `-DataCatalogueFlat`. Then a record from a project server stays valid there. A test checks this, and checks that every tag in a cell, without its `-`, is a `profileTags` value of a profile in `data/_profiles`. On an existing server, a new term in a filled cell arrives when someone next creates a schema from a profile that has the term.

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

firstCreateSchemasIfMissing:
  - name: catalogue
    profile: _profiles/DataCatalogue.yaml
    importDemoData: true
  - name: SharedStaging
    profile: _profiles/SharedStaging.yaml
    importDemoData: true
```
