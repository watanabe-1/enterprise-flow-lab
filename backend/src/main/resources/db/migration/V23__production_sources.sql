-- Check the other direction too. A missing link cannot be found by scanning payments alone.
ALTER VIEW production_problems RENAME TO production_amount_problems;
CREATE VIEW production_problems AS
 SELECT * FROM production_amount_problems
 UNION ALL
 SELECT s.business_date,'FX_LINK',s.document
 FROM settlement s JOIN logistics_doc d ON d.number=s.document
 JOIN import_contract c ON c.order_no=d.source
 LEFT JOIN import_payment p ON p.receipt=d.number AND p.payment=s.id
 WHERE p.payment IS NULL
 UNION ALL
 SELECT e.business_date,'FX_CONTRACT',d.number
 FROM logistics_doc d JOIN logistics_event e ON e.number=d.number AND e.action='ACCEPT'
 JOIN import_contract c ON c.order_no=d.source
 LEFT JOIN trade_price t ON t.number=c.order_no
 WHERE t.unit_price IS DISTINCT FROM round(c.usd*c.rate)
 UNION ALL
 SELECT e.business_date,'BUILD_LINK',e.number
 FROM logistics_event e LEFT JOIN work_order w ON w.number=e.number
 WHERE e.action IN ('CONSUME','BUILD') AND w.state IS DISTINCT FROM 'DONE'
 UNION ALL
 SELECT (r.recorded_at AT TIME ZONE 'Asia/Tokyo')::date,'SOURCE_LINK',r.result
 FROM production_request r
 LEFT JOIN import_contract c ON r.result=c.order_no
 LEFT JOIN import_payment p ON r.result=p.receipt
 LEFT JOIN settlement s ON s.id=p.payment
 LEFT JOIN work_order w ON r.result=w.number
 WHERE CASE r.payload->>'action'
 WHEN 'IMPORT' THEN c.usd IS DISTINCT FROM (r.payload->>'usd')::numeric
                    OR c.rate IS DISTINCT FROM (r.payload->>'rate')::numeric
 WHEN 'PAY_USD' THEN p.rate IS DISTINCT FROM (r.payload->>'rate')::numeric
                    OR (s.actor,s.request_key) IS DISTINCT FROM (r.actor,r.request_key)
 WHEN 'FINISH' THEN w.state IS DISTINCT FROM 'DONE'
                    OR w.labor IS DISTINCT FROM (r.payload->>'labor')::bigint
                    OR w.overhead IS DISTINCT FROM (r.payload->>'overhead')::bigint
 ELSE false END;

CREATE OR REPLACE VIEW close_problems AS
 SELECT * FROM domestic_close_problems
 UNION ALL
 SELECT r.period_end,p.reason,p.reference FROM close_run r
 JOIN production_problems p ON p.business_date IS NULL OR p.business_date<=r.period_end;
