-- Keep the approved plan and standard independently checkable against their original requests.
ALTER VIEW production_problems RENAME TO production_execution_problems;
CREATE VIEW production_problems AS
 SELECT * FROM production_execution_problems
 UNION ALL
 SELECT (r.recorded_at AT TIME ZONE 'Asia/Tokyo')::date,'BOM',coalesce(b.product,r.result)
 FROM bill_material b FULL JOIN (SELECT * FROM production_request WHERE payload->>'action'='BOM') r
 ON r.result=b.product
 WHERE (b.product,b.component,b.per_unit,b.standard) IS DISTINCT FROM
       (r.payload->>'product',r.payload->>'component',(r.payload->>'per')::integer,(r.payload->>'standard')::bigint)
 UNION ALL
 SELECT (r.recorded_at AT TIME ZONE 'Asia/Tokyo')::date,'PLAN',coalesce(w.number,r.result)
 FROM work_order w FULL JOIN (SELECT * FROM production_request WHERE payload->>'action'='PLAN') r
 ON r.result=w.number
 WHERE (w.product,w.quantity,w.partner,w.warehouse,w.bin) IS DISTINCT FROM
       (r.payload->>'product',(r.payload->>'quantity')::integer,r.payload->>'partner',r.payload->>'warehouse',r.payload->>'bin')
 UNION ALL
 SELECT (r.recorded_at AT TIME ZONE 'Asia/Tokyo')::date,'STAGE',w.number
 FROM work_order w JOIN production_request r ON r.result=w.number AND r.payload->>'action'='PLAN'
 WHERE (w.state IN ('STARTED','DONE')) <> EXISTS(SELECT 1 FROM production_request s
  WHERE s.result=w.number AND s.payload->>'action'='START' AND s.payload->>'number'=w.number)
 OR (w.state='DONE') <> EXISTS(SELECT 1 FROM production_request f
  WHERE f.result=w.number AND f.payload->>'action'='FINISH' AND f.payload->>'number'=w.number);

CREATE OR REPLACE VIEW close_problems AS
 SELECT * FROM domestic_close_problems
 UNION ALL
 SELECT r.period_end,p.reason,p.reference FROM close_run r
 JOIN production_problems p ON p.business_date IS NULL OR p.business_date<=r.period_end;
