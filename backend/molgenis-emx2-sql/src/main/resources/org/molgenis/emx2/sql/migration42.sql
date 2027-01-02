-- A row policy records which root table it reads; subclass and root share their primary key.
DO
$$
    DECLARE
        policyrow  record;
        keymatch   text;
        expression text;
    BEGIN
        FOR policyrow IN SELECT DISTINCT p.polrelid,
                                         subclassschema.nspname AS subclassschema,
                                         subclass.relname       AS subclassname,
                                         rootschema.nspname     AS rootschema,
                                         root.relname           AS rootname
                         FROM pg_policy p
                                  JOIN pg_class subclass ON subclass.oid = p.polrelid
                                  JOIN pg_namespace subclassschema ON subclassschema.oid = subclass.relnamespace
                                  JOIN pg_depend d ON d.classid = 'pg_policy'::regclass
                             AND d.objid = p.oid
                             AND d.refclassid = 'pg_class'::regclass
                             AND d.refobjid <> p.polrelid
                                  JOIN pg_class root ON root.oid = d.refobjid
                                  JOIN pg_namespace rootschema ON rootschema.oid = root.relnamespace
                         WHERE p.polname = 'mg_roles_row_match'
            LOOP
                SELECT string_agg(format('root_row.%1$I = %2$I.%3$I.%1$I', a.attname,
                                         policyrow.subclassschema, policyrow.subclassname),
                                  ' AND ' ORDER BY key.position)
                INTO keymatch
                FROM pg_index i
                         CROSS JOIN LATERAL unnest(i.indkey) WITH ORDINALITY AS key(attnum, position)
                         JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = key.attnum
                WHERE i.indrelid = policyrow.polrelid
                  AND i.indisprimary;

                expression := format(
                        'EXISTS (SELECT 1 AS one FROM %I.%I AS root_row, unnest(root_row.mg_roles) AS role_name'
                            || ' WHERE %s AND pg_has_role(current_user, %L || role_name, ''member''))',
                        policyrow.rootschema, policyrow.rootname, keymatch,
                        'MG_ROLE_' || policyrow.rootschema || '/');

                EXECUTE format('ALTER POLICY mg_roles_row_match ON %I.%I USING (%s) WITH CHECK (%s)',
                               policyrow.subclassschema, policyrow.subclassname, expression, expression);
            END LOOP;
    END;
$$ LANGUAGE plpgsql;
