# Architecture notes

EMX2 consists of a 'server' and a 'client' part. The server code is written in java and can be found in 'backend'. The
client code is written in vue and can be found in 'apps'. Most interaction between client and server uses GraphQL.

## Uses postgresql schemas

The core of EMX2 is that data is organised using Postgresql schemas. Each schema has the roles 'manager', 'editor', 'viewer','aggregator'.
Each schema is served on its own path. E.g. http://localhost:8080/pet%20store

## Graphql is automatically served per schema

EMX2 creates a graphql endpoint per schema. Depending on user permissions (you probably need to signin) you get more or
less detail in the schema. You can signin/signup/signout via graphql.

## Apps are automatically served per schema

To make app development easy each app is automatically served on each schema.
E.g. http://localhost:8080/pet%20store/tables/ will serve app in /apps/tables/ (don't forget trailing /)
Then within your app, you will have graphql simply at 'graphql' path. This makes it easy to have apps run in different
contexts.

## Custom apps

MOLGENIS has a feature where you can add a folder next to the ```
molgenis-emx2-<version>-all.jar``` named ```custom-app``` where you can serve your own app.

Within this folder, you can then place your own ```html``` files, optionally in subfolders and then they will be 
available on ```https://<molgenis-url>/apps/``` and ```https://<molgenis-url>/<schema>/```

**Example**: 
```cli
molgenis-emx2-<version>-all.jar
custom-app
     |_ my-app
          |_ index.html
          |_ assets
                |_ my-theme.css
```

This is now accessible on ```https://<molgenis-url>/apps/example-app```. It automatically searches for an html file when no 
extension is given. This also makes it work with SPA.

### Serving your own Single Page Application (SPA)

To correctly serve a SPA using a framework like Vue with a router, it is recommended that you use hash routing. Else you have to know on exacty which schema you want it to be served and set the base accordingly in the app.

**Vue3 example**
```javascript
const router = createRouter({
  history: createWebHashHistory(import.meta.env.BASE_URL),
  routes
})
```

**Example custom app**

The folder `custom-app/example-app` in the MOLGENIS repository holds a small app without a build step. It makes one API
call and reads its route from the address. Open it on ```https://<your-molgenis-url>/apps/example-app```.

### Make your app work under a path

MOLGENIS can [run under a path](run_java.md#run-under-a-path), such as `/molgenis`. To make one build of your app work on
every site:

* Use relative URLs for scripts, styles and images. With Vite, set `base: "./"`. In `index.html`, MOLGENIS also corrects
  `src`, `href` and `action` URLs that start with `/`. It does not change URLs in your scripts and styles, or in `srcset`.
* Put `window.MOLGENIS_BASE_PATH` in front of every API call. MOLGENIS sets it in your `index.html`. It holds the path, such
  as `/molgenis`, or an empty string when the site has no path.
* Hash routing needs no change. If you use a history router, put the same value in front of its base. MOLGENIS has no page at
  the address of a route, so a reload on `/apps/my-app/about` gives a 404.

```javascript
const basePath = window.MOLGENIS_BASE_PATH ?? "";

fetch(`${basePath}/api/graphql`, {
  method: "POST",
  body: JSON.stringify({ query: "{_schemas{id}}" }),
});

const router = createRouter({
  history: createWebHistory(`${basePath}/apps/my-app/`),
  routes,
});
```

### Customizing the folder

You can also use an environment variable to point to the folder. It has to be the complete path like:

```CUSTOM_APP_PATH=c:/path/to/app```

Or you can start the jar with the following command
```
java -DCUSTOM_APP_PATH=c:/path/to/app -jar molgenis-emx2-<version>-SNAPSHOT-all.jar
```


## Each schema has settings endpoint

To ease creation of user settings, each schema has _settings endpoint in grahpq that can be edited by users with the manager
role. This is simply a hashmap of the form:

```
_settings:[
{key: 'name', value:'some value'}
]
```

Each app can decide what settings to implement. Obviously, you should namespace settings to prevent name conflicts. Good
practice is to use 'appname'.'key' as key names. Current examples of settings are 'menu' (for changing links in the
menu, value is a json string), 'cssURL' (for changing the bootstrap link to another css file), 'page' (for creating
custom pages).

## Reusable 'Molgenis' component as context

To ease app development there is a 'Molgenis' wrapper vue component that you can use as a starting point for your apps.
This component provides menu, css url and signin/out buttons.

## Files

Files are stored within postgresql as blob. This given that experience learns that most file data is small. We expect
that if you have big files you will simply link to them.
