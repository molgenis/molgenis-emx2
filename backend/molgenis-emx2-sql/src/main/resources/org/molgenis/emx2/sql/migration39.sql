DO $migrate$
DECLARE
    changelog RECORD;
BEGIN
    FOR changelog IN
        SELECT n.nspname AS schema_name, 'MG_ROLE_' || n.nspname || '/Member' AS member_role
        FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE c.relname = 'mg_changelog' AND c.relkind = 'r'
    LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = changelog.member_role) THEN
            EXECUTE format('GRANT INSERT ON %I.mg_changelog TO %I', changelog.schema_name, changelog.member_role);
        END IF;
    END LOOP;
END
$migrate$;
