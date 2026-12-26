-- Run as the dedicated local PostgreSQL owner. Keep only table fingerprints.
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SELECT json_build_object(
  'system', (SELECT system_identifier::text FROM pg_control_system()),
  'products', (SELECT json_agg(p ORDER BY sku) FROM product p),
  'tables', (
    SELECT json_object_agg(relname, fingerprint)
    FROM (
      SELECT relname, (xpath('/row/hash/text()', query_to_xml(
        format('SELECT encode(sha256(convert_to(coalesce(jsonb_agg(r ORDER BY to_jsonb(r))::text, ''[]''), ''UTF8'')), ''hex'') AS hash FROM public.%I r', relname),
        false, true, '')))[1]::text AS fingerprint
      FROM pg_class
      WHERE relnamespace = 'public'::regnamespace AND relkind = 'r'
    ) checks
  )
)::jsonb;
COMMIT;
