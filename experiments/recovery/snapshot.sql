-- Compare every column at the cutoff. Only the replayed payment gets a new timestamp.
SET TIME ZONE 'UTC';
SELECT format(
 $sql$SELECT 'rows', %L, encode(sha256(convert_to(coalesce(jsonb_agg(v ORDER BY v)::text,'[]'),'UTF8')),'hex')
 FROM (SELECT %s AS v FROM public.%I AS t) q$sql$,
 relname, CASE WHEN relname='settlement' THEN
 format($row$CASE WHEN t.actor='accounting' AND t.request_key::text=%L
 THEN to_jsonb(t)-'created_at' ELSE to_jsonb(t) END$row$, :'replay_key')
 ELSE 'to_jsonb(t)' END, relname)
 FROM pg_class WHERE relnamespace='public'::regnamespace AND (relkind='r' OR relname='open_items')
 ORDER BY relname
\gexec
SELECT format('SELECT ''sequence'',%L,last_value::text||''/''||is_called::text FROM public.%I',relname,relname)
 FROM pg_class WHERE relnamespace='public'::regnamespace AND relkind='S' ORDER BY relname
\gexec
