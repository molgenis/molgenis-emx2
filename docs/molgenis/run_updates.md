# Updating your MOLGENIS

To update MOLGENIS you just need to upgrade the *.jar (or in the case of kubernetes/docker, the docker file).

## Migrations

if you deploy a newer MOLGENIS version on existing postgresql instance, MOLGENIS will attempt to migrate your postgresql
schemas such that it keeps on working. If it cannot MOLGENIS will throw an exception and you will need to start with
empty postgresql database. Importantly, migrations might not fix your data so please always read release notes on
breaking changes.

## Upgrade PostgreSQL from 15 to 18

MOLGENIS needs PostgreSQL 18. PostgreSQL 18 cannot read a data folder that PostgreSQL 15 wrote, so you
move the data with a dump and a restore. If you start the new version on the old folder, PostgreSQL
stops with `database files are incompatible with server`, and MOLGENIS does not start. Your data stays
in the folder.

### Docker compose

1. With the old version still running, dump the database:
   `docker compose exec -T postgres pg_dumpall -U postgres > molgenis-15.sql`.
   Check that `molgenis-15.sql` is not empty.
2. Stop the containers: `docker compose down`.
3. Move the old data folder aside: `mv psql_data psql_data_15`.
4. Download the new [docker-compose.yml](https://github.com/molgenis/molgenis-emx2/blob/master/docker-compose.yml).
5. Start only PostgreSQL: `docker compose up -d postgres`.
6. Restore the dump:
   `docker compose exec -T postgres psql -U postgres -d postgres < molgenis-15.sql`.
   Errors that a role or the database `molgenis` already exists are expected.
7. Start the rest: `docker compose up -d`.
8. When MOLGENIS shows your data, delete `psql_data_15`.

### Helm

The chart runs PostgreSQL and MOLGENIS in one pod, and its volume claim ends in `-postgres-pv`.
Uninstalling the release deletes that claim, so from step 2 on the dump is your only copy.

1. Dump the database from the running pod:
   `kubectl exec <pod> -c postgres -- pg_dumpall -U postgres > molgenis-15.sql`.
   Check that `molgenis-15.sql` is not empty.
2. Uninstall the release: `helm uninstall <release>`.
3. Install the new chart with your values. MOLGENIS starts on an empty database.
4. Drop that database, so the restore can create it again:
   `kubectl exec <new pod> -c postgres -- psql -U postgres -d postgres -c 'DROP DATABASE molgenis WITH (FORCE)'`.
5. Restore the dump:
   `kubectl exec -i <new pod> -c postgres -- psql -U postgres -d postgres < molgenis-15.sql`.
   Errors that a role already exists are expected.
6. Restart the pod, so MOLGENIS reads the restored database: `kubectl delete pod <new pod>`.

## Delete all schemas tool

To delete all the MOLGENIS generated schemas, roles and users in the postgresql and return to clean state, run command
below. Caution: this will delete all MOLGENIS generated roles (MG_ROLE*, MG_USER*) and all schemas except public

Download the appropriate *.jar release and run command:

```java -cp molgenis-emx2-<version>-all.jar org.molgenis.emx2.sql.AToolToCleanDatabase```

If you have the sourcecode you can also run:
```./gradlew cleandb```

Currently there is no know way to execute this via docker image.