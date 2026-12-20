# Run using java and postgresql

Steps:

* Install [Postgresql 18](https://www.postgresql.org/download/) (for macOS we recommend using [Postgres.app](https://postgresapp.com/))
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
* `MOLGENIS_CUBE_WORK_MEM_MB` // memory in MB that each cube query may use per sort or hash step before it spills to disk, default 256
* `MOLGENIS_CUBE_MAX_TIMEOUT_SECONDS` // the highest time limit in seconds a cube query may ask for with its `timeout`, default 600
* `MOLGENIS_CUBE_MAX_CONCURRENT` // the number of cube queries the server runs at once, default 3. A cube that arrives when all places are taken waits for at most its time limit, and is refused after that
* `MOLGENIS_SERVICE_URL` // must be a valid URL with scheme and host, used to reference back to the service in generated links, e.g. in emails, and to recognise requests from the pages of the server itself. Recommended when the server runs behind a reverse proxy, see [Troubleshooting](dev_troubleshooting.md#uploads-and-other-changes-fail-with-cross-site-request-rejected-origin-does-not-match-this-server)

For example:

```console
java -DMOLGENIS_POSTGRES_URI=jdbc:postgresql:mydatabase -DMOLGENIS_HTTP_PORT=9090 -jar molgenis-emx2-<version>-all.jar
```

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