DO $migrate$
DECLARE
    changelog RECORD;
    grantee   name;
BEGIN
    FOR changelog IN
        SELECT n.nspname AS schema_name, c.oid AS table_oid, 'MG_ROLE_' || n.nspname || '/' AS role_prefix
        FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE c.relname = 'mg_changelog' AND c.relkind = 'r'
    LOOP
        FOR grantee IN
            SELECT DISTINCT r.rolname
            FROM pg_class c, aclexplode(c.relacl) acl JOIN pg_roles r ON r.oid = acl.grantee
            WHERE c.oid = changelog.table_oid
              AND left(r.rolname, length(changelog.role_prefix)) = changelog.role_prefix
        LOOP
            EXECUTE format('REVOKE ALL ON %I.mg_changelog FROM %I', changelog.schema_name, grantee);
        END LOOP;

        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = changelog.role_prefix || 'Member') THEN
            EXECUTE format('GRANT INSERT ON %I.mg_changelog TO %I', changelog.schema_name, changelog.role_prefix || 'Member');
        END IF;
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = changelog.role_prefix || 'Manager') THEN
            EXECUTE format('GRANT SELECT ON %I.mg_changelog TO %I', changelog.schema_name, changelog.role_prefix || 'Manager');
        END IF;
    END LOOP;
END
$migrate$;
