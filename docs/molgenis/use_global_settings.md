# Admin settings

You can find the 'admin' menu when on the MOLGENIS start page, when you view the list of databases (click the MOLGENIS
logo to get there). Only when signed in as 'admin' user will this menu item be shown.

Database settings currently supported:
* LANDING_PAGE - to change landing page from default /apps/central to something else. Use `{basePath}` for a page of this site, see [Links under a path](use_database_settings.md#links-under-a-path)
* locales - to enable internationalization (i18n), experimental. Should be javascript array, default ```["en"]```

Schema settings currently supported:
* menu - will be set by the 'settings' app on database and schema level
* pages - will be set by the pages app, access via settings app
* reports - will be set by the reports app

### New ui (tailwind-based) settings (Alpha non-stable feature)

In the new ui, the settings are listed on the 'Settings' tab of the admin page (```/admin/settings```).
Only admins can open this page to view, create, edit and delete settings.
The settings themselves can be read by everyone through the API, so do not store secrets in them.

#### Landing page
Set the landing page with the optional SYSTEM_LANDING_PAGE setting

- key: ```SYSTEM_LANDING_PAGE```
- value: a string containing valid json object with the following properties:

```ts
interface Link {
    location: string;
    linkType?: "spaLink" | "internalPageLink" | "externalLink"; // optional, default: "spaLink"
}
```

Link types (```linkType```):
 - ```spaLink``` (default): a page inside the 'ui' app, for example ```/pet%20store/Pet```.
 - ```internalPageLink```: a page on this server outside the 'ui' app, for example ```directory-demo/directory#/catalogue```.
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
#### Banner
Set the application banner with the optional SYSTEM_BANNER_HTML setting:

- key: ```SYSTEM_BANNER_HTML```
- value: a string containing just simple text or valid HTML code to be displayed in the banner on top of the page. 

If not set or an empty string, no banner will be shown.

Please note that most standard HTML style tags are rendered without their default browser styling (e.g. h1 is not shown as a large bold heading by default). 
To apply custom styling, an explicit style element with CSS should be included in the value and applied to the text. 

for example:
```html
<style>
    .warning {
        width: 100%;
        background-color: #ec6707;
        line-height: 2;
        text-align: center;
        color: white;
        font-weight: bold;
        font-size: 20px;
            }
</style>
    <span class="warning">Warning banner example</span>
```

or just hook into the tailwind system:

```html
<div role="banner" class="p-7.5 w-[90%] bg-warning">
    <h2 class="text-body-base">Warning</h2>
    <p class="text-center">This is a tailwind styled banner</p>
</div>
```

#### Theme
Set the theme of the ui app with the optional UI_THEME setting:

- key: ```UI_THEME```
- value: the name of the theme, for example ```molgenis```, ```umcg```, ```aumc```, ```hdsu```, ```uncan-connect```, ```light``` or ```dark```

If not set or an empty string, the default theme is used and users can switch between light and dark mode.

If set to ```light``` or ```dark```, that mode is used as the default and users can still switch between light and dark mode.

If set to any other theme, that theme is always used and the light/dark theme switch is hidden.

The theme can be overridden per database with the ```SCHEMA_UI_THEME``` database setting.
The theme is fetched once when the app is loaded, so changes take effect after reloading the page.


## User management

Currently you can use the admin menu to view the users currently registered in the system. In addition you can create a
new user and/or set a user password.

## Disable the pet store database

By default, the _pet store_ demonstration database is loaded when MOLGENIS is started for the first time to ensure the database connection is working as intended.
Admins can disable this feature using the Java environment variable `MOLGENIS_EXCLUDE_PETSTORE_DEMO`.
This variable is `FALSE` by default.
Setting it to `TRUE` will disable the automatic loading of the _pet store_.
To disable, the environment variable should be set as follows: `MOLGENIS_EXCLUDE_PETSTORE_DEMO=TRUE`.
