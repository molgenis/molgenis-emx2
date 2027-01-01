-- Must run outside a transaction: all tables together can need more locks than PostgreSQL has.
DO $migration$
DECLARE
  t RECORD;
BEGIN
  FOR t IN
    WITH RECURSIVE levels AS (
      SELECT table_schema, table_name, table_schema AS level_schema, table_name AS level_table, 0 AS depth
      FROM "MOLGENIS".table_metadata
      UNION ALL
      SELECT l.table_schema, l.table_name, coalesce(m.import_schema, m.table_schema), m.table_inherits, l.depth + 1
      FROM levels l
      JOIN "MOLGENIS".table_metadata m ON m.table_schema = l.level_schema AND m.table_name = l.level_table
      WHERE m.table_inherits IS NOT NULL
    ),
    stored_columns AS (
      SELECT l.table_schema, l.table_name, l.depth, c.column_name, c.position, c.key = 1 AS is_key,
        c."columnType" IN ('REF', 'REF_ARRAY', 'ONTOLOGY', 'ONTOLOGY_ARRAY', 'SELECT', 'RADIO', 'MULTISELECT', 'CHECKBOX') AS is_link,
        l.depth = 0 AND c.ref_table = l.table_name AND coalesce(c.ref_schema, l.table_schema) = l.table_schema AS is_to_own_table
      FROM levels l
      JOIN "MOLGENIS".column_metadata c ON c.table_schema = l.level_schema AND c.table_name = l.level_table
      WHERE (l.depth = 0 OR c.key = 1)
        AND left(c.column_name, 3) <> 'mg_'
        AND c."columnType" NOT IN ('REFBACK', 'FILE', 'HEADING', 'SECTION')
    ),
    keys AS (
      SELECT table_schema, table_name, array_agg(column_name ORDER BY depth DESC, position, column_name COLLATE "C") AS parts, bool_or(is_link) AS has_link
      FROM stored_columns
      WHERE is_key
      GROUP BY table_schema, table_name
    ),
    text_columns AS (
      SELECT table_schema, table_name, depth, position, column_name, column_name AS name, 0::bigint AS part_nr
      FROM stored_columns
      WHERE NOT is_link
      UNION ALL
      SELECT c.table_schema, c.table_name, c.depth, c.position, c.column_name,
        CASE WHEN cardinality(k.parts) = 1 THEN c.column_name ELSE c.column_name || '.' || part END, part_nr
      FROM stored_columns c
      JOIN keys k USING (table_schema, table_name)
      CROSS JOIN unnest(k.parts) WITH ORDINALITY AS p (part, part_nr)
      WHERE c.is_link AND c.is_to_own_table AND NOT k.has_link
    ),
    tables_with_removed_links AS (
      SELECT c.table_schema, c.table_name
      FROM stored_columns c
      LEFT JOIN keys k USING (table_schema, table_name)
      WHERE c.is_link AND (NOT c.is_to_own_table OR k.has_link)
    ),
    search_triggers AS (
      SELECT n.nspname AS table_schema, r.relname AS table_name, r.oid AS table_id, g.tgname AS trigger_name,
        p.proname AS function_name, p.prosrc AS old_body,
        (n.nspname, r.relname) IN (SELECT * FROM tables_with_removed_links) AS has_removed_links,
        r.relname || '_TEXT_SEARCH_COLUMN' AS text_column
      FROM pg_trigger g
      JOIN pg_class r ON r.oid = g.tgrelid
      JOIN pg_namespace n ON n.oid = r.relnamespace
      JOIN pg_proc p ON p.oid = g.tgfoid AND p.pronamespace = r.relnamespace
      WHERE p.proname = r.relname || 'search_vector_trigger'
    )
    SELECT s.*, format(E'\nbegin\n\tnew."%s":= '' ''%s  ;\n\treturn new;\nend\n', s.text_column, coalesce(e.terms, '')) AS new_body
    FROM search_triggers s
    JOIN "MOLGENIS".table_metadata m ON m.table_schema = s.table_schema AND m.table_name = s.table_name
    LEFT JOIN LATERAL (
      SELECT string_agg(format(' || coalesce(new."%s"::text,'''') || '' ''', c.name), ''
        ORDER BY c.depth DESC, c.position, c.column_name COLLATE "C", c.part_nr) AS terms
      FROM text_columns c
      JOIN pg_attribute a ON a.attrelid = s.table_id AND a.attname = c.name AND NOT a.attisdropped
      WHERE c.table_schema = s.table_schema AND c.table_name = s.table_name
    ) e ON true
  LOOP
    CONTINUE WHEN t.old_body = t.new_body AND NOT t.has_removed_links;
    EXECUTE format('CREATE OR REPLACE FUNCTION %I.%I() RETURNS trigger LANGUAGE plpgsql AS %L', t.table_schema, t.function_name, t.new_body);
    EXECUTE format('ALTER TABLE %I.%I DISABLE TRIGGER USER', t.table_schema, t.table_name);
    EXECUTE format('ALTER TABLE %I.%I ENABLE TRIGGER %I', t.table_schema, t.table_name, t.trigger_name);
    EXECUTE format('UPDATE %I.%I SET %I = NULL', t.table_schema, t.table_name, t.text_column);
    EXECUTE format('ALTER TABLE %I.%I ENABLE TRIGGER USER', t.table_schema, t.table_name);
    COMMIT;
  END LOOP;
END
$migration$;
