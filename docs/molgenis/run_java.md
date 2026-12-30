# Run using java and postgresql

Steps:

* Install [Postgresql 18](https://www.postgresql.org/download/) (for macOS we recommend using [Postgres.app](https://postgresapp.com/))
* Create postgresql database with name 'molgenis' and a user with user/pass 'molgenis'. On Linux/Mac commandline:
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
* `MOLGENIS_GROUP_BY_WORK_MEM_MB` // memory in MB that each grouped count may use per sort or hash step before it spills to disk, default 64. See [PostgreSQL settings](#postgresql-settings)
* `MOLGENIS_GROUP_BY_MAX_TIMEOUT_SECONDS` // the highest time limit in seconds that a grouped count may ask for with its `timeout`, default 600
* `MOLGENIS_GROUP_BY_MAX_CONCURRENT` // the number of grouped counts that the server runs at once, default 3. A grouped count that arrives when all places are taken waits for at most its time limit, and is refused after that
* `MOLGENIS_SERVICE_URL` // must be a valid URL with scheme and host, used to reference back to the service in generated links, e.g. in emails, and to recognise requests from the pages of the server itself. Recommended when the server runs behind a reverse proxy, see [Troubleshooting](dev_troubleshooting.md#uploads-and-other-changes-fail-with-cross-site-request-rejected-origin-does-not-match-this-server)

For example:

```console
java -DMOLGENIS_POSTGRES_URI=jdbc:postgresql:mydatabase -DMOLGENIS_HTTP_PORT=9090 -jar molgenis-emx2-<version>-all.jar
```

# PostgreSQL settings

MOLGENIS works with the default settings of PostgreSQL. For a server with real data, set these in `postgresql.conf` and restart PostgreSQL:

| Setting | Advice | What it does |
|---|---|---|
| `shared_buffers` | 25% of the memory, so `2GB` on a machine with 8 GB | The memory in which PostgreSQL keeps data that it read before. It is in use all the time |
| `max_locks_per_transaction` | `1024` | Lets one transaction create or drop a schema with many tables |
| `max_parallel_workers` | the default of `8`, or the number of cores when that is lower | The number of extra processes that all queries together can use |
| `work_mem` | the default of `4MB` | The memory per step of a normal query. A grouped count sets its own value |
| `max_connections` | the default of `100` | MOLGENIS uses at most 13 of them |

In a container, also give PostgreSQL at least 256 MB of shared memory (`/dev/shm`). Docker gives 64 MB by default, and a parallel query can fail with an error when it needs more. The `docker-compose.yml` file and the Helm chart of MOLGENIS set it.

## Connections

MOLGENIS keeps 10 connections for normal requests. It adds one for each grouped count that can run at once. That makes 13 by default. When you raise `MOLGENIS_GROUP_BY_MAX_CONCURRENT`, the number grows with it.

Connections that wait use little memory. Queries that run at the same time are what a server must be able to carry:

- **Memory** is the first limit. When the memory runs out, the operating system can stop PostgreSQL, and all users lose their connection.
- **Processor cores** are the second. With more busy queries than cores, every query gets slower, but none fails. As a rule of thumb, a server carries about 2 busy connections per core.

## What a grouped count uses

A [grouped count](dev_graphql.md#grouped-counts), a query on `<table>_groupBy`, reads a lot of data, so MOLGENIS gives it other settings than a normal query. They hold for that query only. A grouped count inside an open transaction does not get them.

| Setting | Value | Why |
|---|---|---|
| `work_mem` | `64MB`, from `MOLGENIS_GROUP_BY_WORK_MEM_MB` | With 4 MB, some queries took twice as long. More than 64 MB did not help in our measurements |
| `max_parallel_workers_per_gather` | `4` | Uses more cores for one query |
| `parallel_tuple_cost` | `0.01` | Without it, 4 workers made one of our queries 3 times slower |
| `parallel_setup_cost` | `10000` | With the default of 1000, a small step can take the workers, and the largest step then runs in one process. We chose the value on tables of up to 15 million rows |
| `enable_sort` | `off` | PostgreSQL then groups in memory where it can, and does not sort first |
| `enable_mergejoin` | `off` | A merge join needs sorted rows, and with a composite key PostgreSQL sometimes matches on its first column only |
| `enable_nestloop` | `off`, except for a grouped count that counts once per set of links | With a filter, PostgreSQL often expects too few rows and then looks them up one by one |

`work_mem` counts per step and per process, and some steps may use twice the value. By default at most 11 processes work for grouped counts: 3 connections and 8 parallel workers. When each of them uses 64 MB, that is 0.7 GB. When you raise `MOLGENIS_GROUP_BY_WORK_MEM_MB` or `MOLGENIS_GROUP_BY_MAX_CONCURRENT`, check that this memory is free.

On a machine with 8 GB that runs both MOLGENIS and PostgreSQL, count with 2 GB for `shared_buffers`, about 2.5 GB for Java and 1 GB for grouped counts. The operating system uses the rest to keep files in memory.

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