-- Run once as superuser in the MOLGENIS database, after you restore a PostgreSQL 15 dump on PostgreSQL 18.
-- If MOLGENIS connects as another user than 'molgenis', add: -v app_role=<user>
\if :{?app_role}
\else
  \set app_role molgenis
\endif
SELECT set_config('upgrade.app_role', :'app_role', false);
SET client_min_messages = warning;

DO $$
DECLARE
  app_role CONSTANT text := current_setting('upgrade.app_role');
  bootstrap_superuser CONSTANT oid := 10;
  r record;
BEGIN
  IF (SELECT rolsuper FROM pg_roles WHERE rolname = app_role) THEN
    RAISE WARNING 'Nothing to do: % is a superuser', app_role;
    RETURN;
  END IF;

  FOR r IN SELECT rolname FROM pg_roles WHERE starts_with(rolname, 'MG_') LOOP
    EXECUTE format('GRANT %I TO %I WITH ADMIN TRUE, INHERIT FALSE, SET FALSE', r.rolname, app_role);
  END LOOP;

  FOR r IN
    SELECT g.rolname AS role_name, m.rolname AS member_name, am.grantor::regrole AS grantor,
           am.admin_option::text, am.inherit_option::text, am.set_option::text
    FROM pg_auth_members am
      JOIN pg_roles g ON g.oid = am.roleid
      JOIN pg_roles m ON m.oid = am.member
    WHERE am.grantor = bootstrap_superuser AND m.rolname <> app_role AND starts_with(g.rolname, 'MG_')
  LOOP
    EXECUTE format('GRANT %I TO %I WITH ADMIN %s, INHERIT %s, SET %s GRANTED BY %I',
      r.role_name, r.member_name, r.admin_option, r.inherit_option, r.set_option, app_role);
    EXECUTE format('REVOKE %I FROM %I GRANTED BY %s', r.role_name, r.member_name, r.grantor);
  END LOOP;

  FOR r IN
    SELECT rolname FROM pg_roles
    WHERE starts_with(rolname, 'MG_USER_') OR (starts_with(rolname, 'MG_ROLE_') AND rolname LIKE '%/Owner')
  LOOP
    EXECUTE format('GRANT %I TO %I GRANTED BY %I', r.rolname, app_role, app_role);
  END LOOP;
END $$;
