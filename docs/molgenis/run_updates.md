# Updating your MOLGENIS

To update MOLGENIS you just need to upgrade the *.jar (or in the case of kubernetes/docker, the docker file).

## Migrations

if you deploy a newer MOLGENIS version on existing postgresql instance, MOLGENIS will attempt to migrate your postgresql
schemas such that it keeps on working. If it cannot MOLGENIS will throw an exception and you will need to start with
empty postgresql database. Importantly, migrations might not fix your data so please always read release notes on
breaking changes.

## Upgrade PostgreSQL from 15 to 18

MOLGENIS supports PostgreSQL 18. It still starts on PostgreSQL 15, with a warning in the log, so you can choose when to
upgrade. PostgreSQL 18 cannot read the data folder of version 15. You move the data with a dump and a restore, and version
15 stays untouched until you remove it.

These steps are for a server on which you installed PostgreSQL yourself, as in [Run using systemd](run_systemd.md). We tried
the dump, the restore and the script with demo data. We did not test the `apt`, `dnf` and `systemctl` commands. **Follow the
steps on a copy of your server first.** That also shows you how long MOLGENIS will be offline.

> Do not use the nightly backup from [Backups](run_backup.md) for this. `pg_dump` leaves out the users and their roles.

1. Update MOLGENIS to the newest version, start it once on version 15, and check that it works. Its migrations must run before
   the move.
2. Install PostgreSQL 18 next to version 15, on port 5433.
   <!-- tabs:start -->
   #### **Ubuntu (apt)**
   The new server gets the first free port. Check with `pg_lsclusters` that this is 5433.
   ```console
   sudo apt install postgresql-18 postgresql-contrib-18 postgresql-client-18
   BIN=/usr/lib/postgresql/18/bin
   ```
   #### **Redhat (yum)**
   ```console
   sudo dnf install -y postgresql18-server postgresql18-contrib
   sudo /usr/pgsql-18/bin/postgresql-18-setup initdb
   echo "port = 5433" | sudo tee -a /var/lib/pgsql/18/data/postgresql.conf
   sudo systemctl start postgresql-18
   BIN=/usr/pgsql-18/bin
   ```
   <!-- tabs:end -->
3. Copy the settings that you changed in `postgresql.conf` and `pg_hba.conf` to version 18, except the port. A dump does not
   hold them. Restart version 18.
4. Stop MOLGENIS. What somebody saves after the dump is lost.
   ```console
   sudo systemctl stop molgenis-emx2
   ```
5. Dump version 15 with the tools of version 18. **A dump made with the tools of version 15 loses all roles of your users**
   when you restore it. The file holds all databases on the server and the password hashes, so keep it private. If you opened
   a new terminal, set `BIN` again as in step 2.
   ```console
   (umask 077; sudo -u postgres $BIN/pg_dumpall -p 5432 > molgenis-15.sql)
   tail -3 molgenis-15.sql
   ```
   The last lines say `PostgreSQL database cluster dump complete`. If they do not, the dump is not complete.
6. Restore the dump in version 18, and let PostgreSQL collect its statistics.
   ```console
   sudo -u postgres $BIN/psql -p 5433 -d postgres < molgenis-15.sql > restore.log 2> restore-errors.log
   cat restore-errors.log
   sudo -u postgres $BIN/vacuumdb -p 5433 --all --analyze-only
   ```
   The only error you should see is `role "postgres" already exists`. Do not continue if you see `permission denied to grant
   privileges`: then the dump was made with the tools of version 15.
7. Download [upgrade-postgres-15-to-18.sql](https://raw.githubusercontent.com/molgenis/molgenis-emx2/master/docs/molgenis/upgrade-postgres-15-to-18.sql)
   and run it. Without it, MOLGENIS cannot remove members or drop schemas from before the upgrade. You can run it again
   without harm.
   ```console
   sudo -u postgres $BIN/psql -p 5433 -d molgenis -v ON_ERROR_STOP=1 < upgrade-postgres-15-to-18.sql
   ```
   If MOLGENIS connects as another user than `molgenis`, add `-v app_role=<user>`. Check that name first, because a second run
   does not repair a run with the wrong user. The script supports one MOLGENIS database user per PostgreSQL server.
8. Stop version 15, keep it from starting after a reboot, and give its port to version 18. Set `port = 5432`
   in the `postgresql.conf` of version 18.
   <!-- tabs:start -->
   #### **Ubuntu (apt)**
   ```console
   echo manual | sudo tee /etc/postgresql/15/main/start.conf
   sudo systemctl stop postgresql@15-main
   sudo sed -i 's/^port = .*/port = 5432/' /etc/postgresql/18/main/postgresql.conf
   sudo systemctl restart postgresql@18-main
   ```
   #### **Redhat (yum)**
   ```console
   sudo systemctl disable --now postgresql-15
   sudo sed -i 's/^port = .*/port = 5432/' /var/lib/pgsql/18/data/postgresql.conf
   sudo systemctl enable postgresql-18
   sudo systemctl restart postgresql-18
   ```
   <!-- tabs:end -->
9. Start MOLGENIS with `sudo systemctl start molgenis-emx2`. Check that you see your data, that you can remove a member from a
   schema, and that the log has no warning about PostgreSQL.
10. When everything works, remove version 15 and delete `molgenis-15.sql`.

To go back before step 10, stop version 18 and keep it from starting, then start version 15 again and start MOLGENIS. On Ubuntu,
write `manual` in `/etc/postgresql/18/main/start.conf` and `auto` in `/etc/postgresql/15/main/start.conf`. On Red Hat, use
`systemctl disable` and `systemctl enable`. What users saved on version 18 is then lost.

**Docker compose and Helm.** The new `docker-compose.yml` and Helm chart run PostgreSQL 18, which cannot read the volume of version
15 and does not start on it. Start with an empty volume, or first dump the old database and restore it as in steps 5 to 7. Make
that dump with `pg_dumpall` from the image of version 18, not from the old container. An older MOLGENIS image does not
start on version 18, so run `docker compose pull` before you start the new `docker-compose.yml`.

## Delete all schemas tool

To delete all the MOLGENIS generated schemas, roles and users in the postgresql and return to clean state, run command
below. Caution: this will delete all MOLGENIS generated roles (MG_ROLE*, MG_USER*) and all schemas except public

Download the appropriate *.jar release and run command:

```java -cp molgenis-emx2-<version>-all.jar org.molgenis.emx2.sql.AToolToCleanDatabase```

If you have the sourcecode you can also run:
```./gradlew cleandb```

Currently there is no know way to execute this via docker image.