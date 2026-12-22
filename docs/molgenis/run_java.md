# Run using java and postgresql

Steps:

* Install [Postgresql 15](https://www.postgresql.org/download/) (for macOS we recommend using [Postgres.app](https://postgresapp.com/))
* Create postgresql database with name 'molgenis' and with superadmin user/pass 'molgenis'. On Linux/Mac commandline:
    ```console
    psql postgres
    ```

    Or on macOS:

    ```
      psql -U postgres
    ```
* Then in psql console paste
    ```console
    create database molgenis;
    create user molgenis with login nosuperuser inherit createrole encrypted password 'molgenis';
    grant all privileges on database molgenis to molgenis;
    ```
* Java 21 required (e.g., [OpenJDK 21](https://adoptium.net/))
* Optionally, if you want to use [scripts](use_scripts_jobs.md) then also install python3
* Download molgenis-emx2-version-all.jar from [releases](https://github.com/molgenis/molgenis-emx2/releases).
* Start molgenis-emx2 using command below (will run on 8080)
    ```console
    java -jar molgenis-emx2-<version>-all.jar
    ```
* Open on http://localhost:8080

Optionally, you can change defaults using either java properties or using env variables:

* `MOLGENIS_POSTGRES_URI`
* `MOLGENIS_POSTGRES_USER`
* `MOLGENIS_POSTGRES_PASS`
* `MOLGENIS_HTTP_PORT`
* `MOLGENIS_ADMIN_PW`
* `MOLGENIS_SERVICE_URL` // must be a valid URL with scheme and host, used to reference back to the service in generated links, e.g. in emails, and to recognise requests from the pages of the server itself. A path in this URL makes MOLGENIS run under that path, see [Run under a path](#run-under-a-path). Recommended when the server runs behind a reverse proxy, see [Troubleshooting](dev_troubleshooting.md#uploads-and-other-changes-fail-with-cross-site-request-rejected-origin-does-not-match-this-server)

For example:

```console
java -DMOLGENIS_POSTGRES_URI=jdbc:postgresql:mydatabase -DMOLGENIS_HTTP_PORT=9090 -jar molgenis-emx2-<version>-all.jar
```

# Run under a path

By default, MOLGENIS uses the whole host name. To share a host with other applications, add a path to
`MOLGENIS_SERVICE_URL`:

```console
java -DMOLGENIS_SERVICE_URL=https://example.org/molgenis -jar molgenis-emx2-<version>-all.jar
```

All pages and APIs are now under `/molgenis`, for example `https://example.org/molgenis/apps/central/`. A request
outside the path gets a 404, so change the URLs in health checks and monitoring too.

* The path can have more than one part, such as `/a/b`. Each part can hold letters, digits, `.`, `_` and `-`.
  MOLGENIS does not start with any other path.
* Do not add a query (`?`) or a fragment (`#`) to the URL.
* The host name cannot hold an underscore. MOLGENIS ignores such a URL, runs without a path and writes a warning to
  the log.
* The server-rendered catalogue and our Helm chart do not support a path.

## Configure the reverse proxy

The proxy must send the full path to MOLGENIS: a request for `https://example.org/molgenis/apps/central/` goes to
`http://localhost:8080/molgenis/apps/central/`. For nginx:

```nginx
location /molgenis/ {
    proxy_pass http://localhost:8080;
    proxy_set_header Host $host;
    proxy_http_version 1.1;
    proxy_read_timeout 600s;
    client_max_body_size 0;
}
```

Do not put a `/` or a path after the port in `proxy_pass`. With `proxy_pass http://localhost:8080/;`, nginx removes
`/molgenis` from the request and every page gives a 404.

For Apache, with `mod_proxy` and `mod_proxy_http`, use the same path on both sides:

```apache
ProxyPreserveHost On
ProxyTimeout 600
ProxyPass "/molgenis" "http://localhost:8080/molgenis"
```

## Before you move an existing site under a path

* **Does `MOLGENIS_SERVICE_URL` already hold a path?** Older versions ignored that path. After the upgrade, the site moves
  under it.
* **Does your proxy already remove the path?** If `MOLGENIS_SERVICE_URL` holds a path and the proxy strips it, the site
  stops working after the upgrade. Send the full path, or take the path out of `MOLGENIS_SERVICE_URL`.
* **Sign-in.** Every URL in `MOLGENIS_OIDC_CALLBACK_URL` must include the path, see
  [Sign-in using Open ID Connect](use_permissions.md#sign-in-using-open-id-connect-oidc).
* **Stored links.** Links that start with `/` still point to the root of the host. Edit them in the menu, in
  `LANDING_PAGE`, in the logo setting and in the text of your pages. See
  [Links under a path](use_database_settings.md#links-under-a-path).
* **RDF.** Identifiers in RDF output hold the URL of the site, so they change too.
* **Scripts and clients.** Add the path to the server URL. The `url` in the answer to an upload or a script run, and
  the `url` of a file column, start with the path. Put only the scheme and host in front of them, not the path again.
* **Security.** Browsers treat all applications on one host name as one site. Put MOLGENIS only beside applications that
  you trust as much as MOLGENIS itself.

# Metrics

MOLGENIS enables metrics api for example to use with prometheus. By default this is disabled. Please on use configure carefully to avoid abuse.

* `MOLGENIS_METRICS_ENABLED=true` enables the metrics on path /api/metrics
* `MOLGENIS_METRICS_PATH=/api/metric` enables the metrics path to be customized

For example:
```shell
java -DMOLGENIS_METRICS_ENABLED=true -jar molgenis-emx2-<version>-all.jar
```

# Matomo AI chatbot tracking

MOLGENIS can report visits from AI chatbots (such as ChatGPT, Claude, Gemini, Mistral, Perplexity and NotebookLM) to a 
[Matomo](https://matomo.org/) instance. Requests are recognized by their User-Agent header, see Matomo's 
[AI chatbot tracking](https://matomo.org/faq/how-to/install-ai-chatbot-tracking/). Other requests are not tracked. By 
default, this is disabled.

* `MATOMO_URL` enables tracking and sets the base URL of the Matomo instance, e.g. `https://matomo.example.org`. Tracking requests are sent to `<MATOMO_URL>/matomo.php`.
* `MATOMO_SITE_ID` sets the ID of the Matomo website the visits are recorded under. Defaults to `1`.

For example:

```shell
java -DMATOMO_URL=https://matomo.example.org -DMATOMO_SITE_ID=3 -jar molgenis-emx2-<version>-all.jar
```

# Tips

## Logging

To enable more detailed logging, you can configure the log4j2.level JVM option. For example:
```shell
java -jar app.jar -Dlog4j2.level=DEBUG
```
This option sets the logging level according to the standard [Log4j2 logging levels](https://logging.apache.org/log4j/2.x/manual/customloglevels.html).


## On mac you can install postgres using [homebrew](https://formulae.brew.sh/formula/postgresql)

* to start/stop the service

```shell
brew services start postgresql
brew services stop postgresql
brew services restart postgresql
```

* to completely wipe postgresql:

```
brew services stop postgresql
rm -R /opt/homebrew/var/postgres
initdb -d  /opt/homebrew/var/postgres
brew services restart postgresql 
```

# FAQ

If you previously had an installation of Molgenis and want to start fresh, check out the [delete all schemas tool document section](run_updates.md#delete-all-schemas-tool)

Alternatively, if you want to execute the ```SQL``` on the database yourself, [here is a link](https://github.com/molgenis/molgenis-emx2/tree/master/backend/molgenis-emx2-sql/src/main/resources/org/molgenis/emx2/sql/utility-sql) to the files.