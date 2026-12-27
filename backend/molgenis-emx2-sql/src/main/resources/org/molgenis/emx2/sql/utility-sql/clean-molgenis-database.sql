DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN
        SELECT schema_name
        FROM information_schema.schemata
        WHERE schema_name NOT LIKE 'pg_%'
          AND schema_name <> 'information_schema'
          AND schema_name <> 'public'
        LOOP
            EXECUTE format('DROP SCHEMA %I CASCADE;', r.schema_name);
            COMMIT;
        END LOOP;
END$$;


DO $$
DECLARE
    r RECORD;
    dbname TEXT := current_database();
    roles TEXT;
BEGIN
    FOR r IN
        SELECT rolname
        FROM pg_roles
        WHERE rolname LIKE 'MG\_%' ESCAPE '\'
            OR rolname LIKE 'test%'
            OR rolname LIKE 'user_%'
        LOOP
            EXECUTE format('REVOKE ALL PRIVILEGES ON DATABASE %I FROM %I;', dbname, r.rolname);
            roles := concat_ws(', ', roles, quote_ident(r.rolname));
        END LOOP;
    IF roles IS NOT NULL THEN
        EXECUTE 'DROP ROLE ' || roles;
    END IF;
END$$;