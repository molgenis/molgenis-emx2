-- Run once as superuser in the MOLGENIS database, after restoring a PostgreSQL 15 dump onto PostgreSQL 18. If MOLGENIS connects as another role than 'molgenis', change app_role.
SET client_min_messages = warning;
DO $$
DECLARE
  app_role CONSTANT text := 'molgenis';
  r record;
BEGIN
  FOR r IN SELECT rolname FROM pg_roles WHERE rolname LIKE 'MG\_%' LOOP
    EXECUTE format('GRANT %I TO %I WITH ADMIN TRUE, INHERIT TRUE, SET TRUE', r.rolname, app_role);
  END LOOP;

  FOR r IN
    SELECT g.rolname AS role_name, m.rolname AS member_name,
           am.admin_option::text AS admin_option, am.inherit_option::text AS inherit_option, am.set_option::text AS set_option
    FROM pg_auth_members am
    JOIN pg_roles g ON g.oid = am.roleid
    JOIN pg_roles m ON m.oid = am.member
    WHERE am.grantor = 10
      AND m.rolname <> app_role
      AND g.rolname LIKE 'MG\_%'
  LOOP
    EXECUTE format('REVOKE %I FROM %I', r.role_name, r.member_name);
    EXECUTE format('GRANT %I TO %I WITH ADMIN %s, INHERIT %s, SET %s GRANTED BY %I',
      r.role_name, r.member_name, r.admin_option, r.inherit_option, r.set_option, app_role);
  END LOOP;
END $$;
