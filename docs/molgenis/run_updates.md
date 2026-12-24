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

Take the server offline for your users before you make the dump, and keep it offline until the restore is done. What
somebody saves after the dump is lost. Tell your users in advance, because a large database takes a while.

Two steps are needed besides the dump and the restore:

- Remove the `GRANTED BY` clauses from the dump. PostgreSQL 18 refuses each `GRANT` line that still has one, and
  then your users lose their permissions.
- After the restore, run [upgrade-postgres-15-to-18.sql](https://github.com/molgenis/molgenis-emx2/blob/master/docs/molgenis/upgrade-postgres-15-to-18.sql) once as superuser. Without it,
  MOLGENIS cannot drop schemas or remove members that existed before the upgrade.

### Docker compose

1. Stop MOLGENIS and keep PostgreSQL running: `docker compose stop emx2`. Then dump the database:
   `docker compose exec -T postgres pg_dumpall -U postgres > molgenis-15.sql`.
   Check that `molgenis-15.sql` is not empty.
2. Remove the `GRANTED BY` clauses:
   `sed -i.bak -E '/^GRANT /s/ GRANTED BY [^;]+;$/;/' molgenis-15.sql`.
3. Stop the containers: `docker compose down`.
4. Move the old data folder aside: `mv psql_data psql_data_15`.
5. Download the new [docker-compose.yml](https://github.com/molgenis/molgenis-emx2/blob/master/docker-compose.yml)
   and [upgrade-postgres-15-to-18.sql](https://github.com/molgenis/molgenis-emx2/blob/master/docs/molgenis/upgrade-postgres-15-to-18.sql).
6. Start only PostgreSQL: `docker compose up -d postgres`.
7. Restore the dump:
   `docker compose exec -T postgres psql -U postgres -d postgres < molgenis-15.sql`.
   Errors that a role or the database `molgenis` already exists are expected.
8. Run the upgrade script:
   `docker compose exec -T postgres psql -U postgres -d molgenis -v ON_ERROR_STOP=1 < upgrade-postgres-15-to-18.sql`.
9. Start the rest: `docker compose up -d`.
10. When MOLGENIS shows your data and you can remove a member from a schema, delete `psql_data_15`.

### Helm

The chart runs PostgreSQL and MOLGENIS in one pod, and its volume claim ends in `-postgres-pv`.
Uninstalling the release deletes that claim, so from step 3 on the dump is your only copy.

1. Block the traffic to the server, for example at your ingress, because MOLGENIS keeps running in the same pod. Then
   dump the database:
   `kubectl exec <pod> -c postgres -- pg_dumpall -U postgres > molgenis-15.sql`.
   Check that `molgenis-15.sql` is not empty.
2. Remove the `GRANTED BY` clauses:
   `sed -i.bak -E '/^GRANT /s/ GRANTED BY [^;]+;$/;/' molgenis-15.sql`.
3. Uninstall the release: `helm uninstall <release>`.
4. Install the new chart with your values. MOLGENIS starts on an empty database.
5. Drop that database, so the restore can create it again:
   `kubectl exec <new pod> -c postgres -- psql -U postgres -d postgres -c 'DROP DATABASE molgenis WITH (FORCE)'`.
6. Restore the dump:
   `kubectl exec -i <new pod> -c postgres -- psql -U postgres -d postgres < molgenis-15.sql`.
   Errors that a role already exists are expected.
7. Run the upgrade script:
   `kubectl exec -i <new pod> -c postgres -- psql -U postgres -d molgenis -v ON_ERROR_STOP=1 < upgrade-postgres-15-to-18.sql`.
8. Restart the pod, so MOLGENIS reads the restored database: `kubectl delete pod <new pod>`.

## Delete all schemas tool

To delete all the MOLGENIS generated schemas, roles and users in the postgresql and return to clean state, run command
below. Caution: this will delete all MOLGENIS generated roles (MG_ROLE*, MG_USER*) and all schemas except public

Download the appropriate *.jar release and run command:

```java -cp molgenis-emx2-<version>-all.jar org.molgenis.emx2.sql.AToolToCleanDatabase```

If you have the sourcecode you can also run:
```./gradlew cleandb```

Currently there is no know way to execute this via docker image.