# Settings

See setting menu.

### New ui (tailwind-based) settings (Alpha non-stable feature)

#### Landing page
Set the landing page with the optional SCHEMA_LANDING_PAGE setting

 - key: ```SCHEMA_LANDING_PAGE```
 - value: a string containing valid json object with the following properties:

```ts
interface Link {
    location: string;
    linkType?: "spaLink" | "internalPageLink" | "externalLink"; // optional, default: "spaLink"
}
```

Link types (```linkType```):
 - ```spaLink``` (default): a page inside the 'ui' app, for example ```/pet%20store/Pet```.
 - ```internalPageLink```: a page on this server outside the 'ui' app, for example ```/directory-demo/directory#/catalogue```.
 - ```externalLink```: a full URL to another site, for example ```https://www.google.com```.

The older ```isSpaLink``` property is no longer read. Settings that use ```"isSpaLink": false``` must change it to ```"linkType": "internalPageLink"``` (or ```"externalLink"``` for a full URL to another site); otherwise the link is treated as a ```spaLink```. The ```link``` property has been renamed to ```location```; settings that still use ```"link"``` must be updated.

example with a page outside of the 'ui' app

```json
{"location": "/directory-demo/directory#/catalogue", "linkType": "internalPageLink"}
```

example with a page inside the 'ui' app

```json
{"location": "/pet%20store/Pet", "linkType": "spaLink"}
```

#### Theme
Set the theme of the ui app for pages of this database with the optional SCHEMA_UI_THEME setting

- key: ```SCHEMA_UI_THEME```
- value: the name of the theme, for example ```molgenis```, ```umcg```, ```aumc```, ```hdsu```, ```uncan-connect```, ```light``` or ```dark```

If not set or an empty string, the ```UI_THEME``` admin setting is used.
If set to a theme other than ```light``` or ```dark```, the light/dark theme switch is hidden.
See the ```UI_THEME``` admin setting for more details.


#### Main menu logo
Set a custom logo in the main menu with the optional logoURL setting

- key: ```logoURL```
- value: a string containing logo location

## Members

## Layout

## Menu

### Links under a path

When MOLGENIS [runs under a path](run_java.md#run-under-a-path), a link that starts with `/` points outside MOLGENIS.
These links work with and without a path:

| Where | Write | For example |
|---|---|---|
| Menu, a page of the same schema | a relative link | `tables` |
| Menu, another page of this site | `{basePath}` in front | `{basePath}/apps/central/` |
| `LANDING_PAGE` admin setting | `{basePath}` in front | `{basePath}/apps/central/` |
| Text of a page, a page of the same schema | a relative link | `../tables/` |
| Logo | the full URL | `https://example.org/images/logo.png` |

MOLGENIS replaces `{basePath}` with the path, or with nothing when the site has no path. It does this only in the menu and
in `LANDING_PAGE`. To link from the menu to another application on the same host, start the link with `/`.

The settings of the new ui below do not need `{basePath}`.

### New ui (tailwind-based) menu (Alpha non-stable feature)
With no configuration, the new ui shows a mix of internal and external links.
Both the default menu and the user-defined menu use the following configuration:

```ts
type Menu = MenuItem[];

interface MenuItem {
  "label": string;
  location: string;
  role?: string;
  key?: string;
  submenu?: Menu;
  linkType?: "spaLink" | "internalPageLink" | "externalLink"; // optional, default: "spaLink"
}
```

The main system menu is defined ui app code

The default schema menu is also defined in the ui app code,
but can be overridden by the user defined menu. 
The user defined menu is stored in the database in the schema settings.
 
**Important**: 
 - The settings key used is ```tw-menu```
 - The settings value should be a valid JSON array
 - Each item's ```linkType``` decides how its ```location``` is used:
   - ```spaLink``` (default): a page inside the 'ui' app. Include the schema, preceded by a slash, for example ```/pet%20store/Pet```.
   - ```internalPageLink```: a page on this server outside the 'ui' app. The app base path is put in front, so leave out the leading slash, for example ```pet%20store/schema```.
   - ```externalLink```: a full URL to another site, used as is, for example ```https://www.google.com```.
 - The older ```isSpaLink``` property is no longer read. Settings that use ```"isSpaLink": false``` must change it to ```"linkType": "internalPageLink"``` (or ```"externalLink"``` for a full URL to another site); otherwise the link is treated as a ```spaLink```. The ```link``` property has been renamed to ```location```; settings that still use ```"link"``` must be updated.

Example: 
```json 
[
  { "label": "Tables", "location": "" },
  {
    "label": "Schema",
    "location": "pet%20store/schema",
    "linkType": "internalPageLink",
    "role": "Viewer"
  },
  {
    "label": "Up/Download",
    "location": "pet%20store/updownload",
    "linkType": "internalPageLink",
    "role": "Viewer"
  },
  {
    "label": "Reports",
    "location": "pet%20store/reports",
    "linkType": "internalPageLink",
    "role": "Viewer"
  },
  {
    "label": "Jobs & Scripts",
    "location": "pet%20store/tasks",
    "linkType": "internalPageLink",
    "role": "Manager"
  },
  { "label": "My Pets", "location": "/pet%20store/Pet" },
  {
    "label": "Help",
    "location": "pet%20store/docs",
    "linkType": "internalPageLink"
  },
  {
    "label": "Manuals",
    "location": "https://www.google.com",
    "linkType": "externalLink"
  }
]
```

### Mobile menu (tw-mobile-menu)

On small screens (narrower than 768px) the header shows the whole menu in a hamburger menu. You can add a second row with up to three shortcut links using the schema setting ```tw-mobile-menu```. Without this setting there is no second row.

**Important**:
 - The settings key used is ```tw-mobile-menu```
 - The value uses the same JSON format as ```tw-menu```
 - The menu can have at most 3 items, and items cannot have a ```submenu```. If the value has more items, uses a submenu or is not valid JSON, the second row is not shown.
 - Items with a ```role``` are only shown to users with that role, as in ```tw-menu```

Example:
```json
[
  { "label": "Tables", "location": "/pet%20store" },
  { "label": "My Pets", "location": "/pet%20store/Pet" },
  {
    "label": "Help",
    "location": "pet%20store/docs",
    "linkType": "internalPageLink"
  }
]
```
