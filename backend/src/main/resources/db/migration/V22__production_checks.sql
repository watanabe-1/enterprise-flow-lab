UPDATE ledger_account SET name='棚卸減耗・為替差損' WHERE code='LOSS' AND name='棚卸減耗';
UPDATE ledger_account SET name='棚卸益・為替差益' WHERE code='GAIN' AND name='棚卸益';

-- Reconcile production and foreign payments against independent source amounts.
CREATE VIEW production_problems AS
 SELECT s.business_date,'FX'::text AS reason,p.receipt AS reference
 FROM import_payment p JOIN settlement s ON s.id=p.payment
 JOIN logistics_doc d ON d.number=p.receipt
 LEFT JOIN import_contract c ON c.order_no=d.source
 LEFT JOIN trade_price t ON t.number=d.source
 LEFT JOIN journal j ON j.settlement_id=s.id
 GROUP BY s.id,p.receipt,c.usd,d.quantity,t.unit_price
 HAVING s.document<>p.receipt OR s.action<>'PAY'
 OR s.amount IS DISTINCT FROM round(c.usd*d.quantity*p.rate)
 OR p.booked IS DISTINCT FROM t.unit_price*d.quantity
 OR count(*) FILTER(WHERE j.debit='AP' AND j.credit='BANK' AND j.amount=s.amount AND j.kind='PAY')<>1
 OR coalesce(sum(j.amount) FILTER(WHERE j.kind='FX_GAIN' AND j.debit='AP' AND j.credit='GAIN'),0)<>greatest(p.booked-s.amount,0)
 OR coalesce(sum(j.amount) FILTER(WHERE j.kind='FX_LOSS' AND j.debit='LOSS' AND j.credit='AP'),0)<>greatest(s.amount-p.booked,0)
 UNION ALL
 SELECT min(e.business_date),'BUILD',w.number
 FROM work_order w JOIN bill_material b ON b.product=w.product
 LEFT JOIN logistics_event e ON e.number=w.number
 LEFT JOIN journal j ON j.event_id=e.id
 WHERE w.state='DONE'
 GROUP BY w.number,b.product
 HAVING count(j.id)<>3 OR count(*) FILTER(WHERE e.action='CONSUME' AND e.sku=b.component AND e.available=-w.quantity*b.per_unit
   AND j.kind='MATERIAL' AND j.debit='COST' AND j.credit='GOODS' AND j.amount=w.material AND j.units=e.available AND j.sku=e.sku)<>1
 OR count(*) FILTER(WHERE e.action='BUILD' AND e.sku=w.product AND e.available=w.quantity
   AND j.kind='FINISH' AND j.debit='GOODS' AND j.credit='COST' AND j.amount=w.material+w.labor+w.overhead AND j.units=e.available AND j.sku=e.sku)<>1
 OR count(*) FILTER(WHERE e.action='BUILD' AND j.kind='PURCHASE' AND j.partner=w.partner
   AND j.debit='COST' AND j.credit='AP' AND j.amount=w.labor+w.overhead)<>1;

ALTER VIEW close_problems RENAME TO domestic_close_problems;
CREATE VIEW close_problems AS
 SELECT * FROM domestic_close_problems
 UNION ALL
 SELECT r.period_end,p.reason,p.reference FROM close_run r
 JOIN production_problems p ON p.business_date IS NULL OR p.business_date<=r.period_end;
