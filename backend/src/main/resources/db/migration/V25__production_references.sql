-- Amounts can balance even when an entry is attached to the wrong document.
ALTER VIEW production_problems RENAME TO production_plan_problems;
CREATE VIEW production_problems AS
 SELECT * FROM production_plan_problems
 UNION ALL
 SELECT min(e.business_date),'BUILD_LINK',w.number
 FROM work_order w
 LEFT JOIN logistics_doc d ON d.number=w.number
 LEFT JOIN logistics_event e ON e.number=w.number
 LEFT JOIN production_request r ON r.actor=e.actor AND r.request_key=e.request_key
 LEFT JOIN journal j ON j.event_id=e.id
 WHERE w.state='DONE'
 GROUP BY w.number
 HAVING count(DISTINCT e.id)<>2 OR count(DISTINCT e.business_date)<>1
 OR bool_or((d.kind,d.state,d.partner_id,d.sku,d.quantity,d.warehouse,d.bin,d.serial)
   IS DISTINCT FROM ('BUILD','DONE',w.partner,w.product,w.quantity,w.warehouse,w.bin,''))
 OR bool_or((e.warehouse,e.bin,e.serial,e.actor,e.current_state,e.waiting,e.reserved,e.isolated)
   IS DISTINCT FROM (w.warehouse,w.bin,'',d.actor,'DONE',0,0,0))
 OR bool_or((r.result,r.payload->>'action',r.payload->>'number') IS DISTINCT FROM (w.number,'FINISH',w.number))
 OR bool_or((j.document,j.sku,j.serial,j.business_date,j.actor,j.partner)
   IS DISTINCT FROM (w.number,e.sku,e.serial,e.business_date,e.actor,CASE WHEN j.kind='PURCHASE' THEN w.partner END))
 UNION ALL
 SELECT s.business_date,'FX_LINK',p.receipt
 FROM import_payment p JOIN settlement s ON s.id=p.payment
 JOIN logistics_doc d ON d.number=p.receipt
 LEFT JOIN production_request r ON r.actor=s.actor AND r.request_key=s.request_key
 LEFT JOIN journal j ON j.settlement_id=s.id
 GROUP BY s.id,p.receipt
 HAVING count(j.id)<>CASE WHEN p.booked=s.amount THEN 1 ELSE 2 END
 OR bool_or((r.result,r.payload->>'action',r.payload->>'receipt') IS DISTINCT FROM (p.receipt,'PAY_USD',p.receipt))
 OR bool_or((j.document,j.sku,j.serial,j.partner,j.business_date,j.actor)
   IS DISTINCT FROM (p.receipt,d.sku,d.serial,d.partner_id,s.business_date,s.actor))
 UNION ALL
 SELECT (e.occurred_at AT TIME ZONE 'Asia/Tokyo')::date,'FX_CONTRACT',c.order_no
 FROM import_contract c JOIN logistics_doc d ON d.number=c.order_no
 LEFT JOIN logistics_event e ON e.number=d.number AND e.action='ORDER'
 WHERE NOT EXISTS(SELECT 1 FROM production_request r WHERE r.actor=d.actor AND r.result=c.order_no
    AND r.payload->>'action'='IMPORT' AND r.payload->>'order'=c.order_no);

CREATE OR REPLACE VIEW close_problems AS
 SELECT * FROM domestic_close_problems
 UNION ALL
 SELECT r.period_end,p.reason,p.reference FROM close_run r
 JOIN production_problems p ON p.business_date IS NULL OR p.business_date<=r.period_end;
