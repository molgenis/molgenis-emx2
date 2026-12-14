-- Only 'Manager' and up may read the changelog. Migrations 10, 21 and 35 granted SELECT on all
-- tables in a schema to 'Aggregator', 'Exists' and 'Member', which included mg_changelog.
DO $migrate$
DECLARE
    changelog RECORD;
BEGIN
    FOR changelog IN
        SELECT n.nspname AS schema_name, r.rolname AS role_name
        FROM pg_class c
            JOIN pg_namespace n ON n.oid = c.relnamespace
            CROSS JOIN unnest(ARRAY['Member', 'Exists', 'Range', 'Aggregator', 'Count', 'Viewer', 'Editor']) AS system_role
            JOIN pg_roles r ON r.rolname = 'MG_ROLE_' || n.nspname || '/' || system_role
        WHERE c.relname = 'mg_changelog' AND c.relkind = 'r'
    LOOP
        EXECUTE format('REVOKE SELECT ON %I.mg_changelog FROM %I', changelog.schema_name, changelog.role_name);
    END LOOP;
END
$migrate$;
