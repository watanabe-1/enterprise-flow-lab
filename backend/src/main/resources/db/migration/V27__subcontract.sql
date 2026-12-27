INSERT INTO ledger_account VALUES ('WIP','仕掛品');
ALTER TABLE annual_opening DROP CONSTRAINT annual_opening_code_check;
ALTER TABLE annual_opening ADD CONSTRAINT annual_opening_code_check
 CHECK(code IN ('AR','AP','GOODS','BANK','REFUND','RETAINED','WIP'));

-- Introduce WIP on reports from the first period with a posting, even after full receipt.
CREATE OR REPLACE FUNCTION capture_close_accounts() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO close_account(period_end,code,name)
 SELECT NEW.period_end,code,name FROM ledger_account
 WHERE code<>'WIP' OR EXISTS(SELECT 1 FROM journal WHERE business_date<=NEW.period_end
                            AND 'WIP' IN (debit,credit));
 RETURN NEW;
END;
$$;

ALTER TABLE logistics_doc DROP CONSTRAINT logistics_doc_kind_check;
ALTER TABLE logistics_doc ADD CONSTRAINT logistics_doc_kind_check
 CHECK(kind IN ('ORDER','RECEIPT','SALE','SHIPMENT','RETURN','ADJUSTMENT','COUNT','BUILD','SUPPLY','INSPECT'));

CREATE TABLE subcontract_issue (
 number text PRIMARY KEY REFERENCES work_order,
 document text NOT NULL UNIQUE REFERENCES logistics_doc,
 material bigint NOT NULL CHECK(material>0),
 issued_on date NOT NULL
);
CREATE SEQUENCE inspection_number;
CREATE TABLE subcontract_receipt (
 document text PRIMARY KEY REFERENCES logistics_doc,
 number text NOT NULL REFERENCES subcontract_issue,
 accepted_on date NOT NULL,
 quantity integer NOT NULL CHECK(quantity>0),
 material bigint NOT NULL CHECK(material>0),
 fee bigint NOT NULL CHECK(fee>0)
);
CREATE INDEX subcontract_order ON subcontract_receipt(number);

CREATE VIEW subcontract_balance AS
 SELECT s.number,s.issued_on,s.material,coalesce(sum(r.quantity),0) AS accepted,
 s.material-coalesce(sum(r.material),0) AS remaining,coalesce(sum(r.fee),0) AS fees
 FROM subcontract_issue s LEFT JOIN subcontract_receipt r USING(number)
 GROUP BY s.number;

-- Retain V21 controls and count the two new types of physical movement.
CREATE OR REPLACE VIEW close_book_problems AS
WITH expected_days AS (
 SELECT period_end,day,sum(entries) AS entries,sum(debit) AS turnover
 FROM close_expected GROUP BY period_end,day
), history AS (
 SELECT r.period_end,j.id,j.business_date,j.debit,j.credit,j.amount,j.document,j.partner,
 j.sku,j.serial,j.units,j.event_id,j.settlement_id,j.kind
 FROM close_run r JOIN journal j ON j.business_date<=r.period_end
), quantity AS (
 SELECT r.period_end,e.sku,e.serial,
 sum(CASE WHEN e.action='ACCEPT' THEN d.quantity
 WHEN e.action IN ('SHIP','RETURN','APPROVE','TRANSFER_IN','AUTHORIZE','CONSUME','BUILD','SUPPLY','INSPECT') THEN e.available+e.isolated+e.reserved
 ELSE 0 END) AS owned
 FROM close_run r JOIN logistics_event e ON e.business_date<=r.period_end
 JOIN accounting_mode m ON e.sku=m.sku AND m.valued
 JOIN logistics_doc d ON d.number=e.number
 GROUP BY r.period_end,e.sku,e.serial
), payments AS (
 SELECT r.period_end,s.id,s.document,s.business_date,s.amount,
 CASE WHEN (coalesce(o.action,s.action)='COLLECT')=(s.original IS NULL) THEN s.amount ELSE -s.amount END AS change
 FROM close_run r JOIN settlement s ON s.business_date<=r.period_end
 LEFT JOIN settlement o ON o.id=s.original
), required AS (
 SELECT r.period_end,e.id,e.number,e.action,e.business_date FROM close_run r
 JOIN logistics_event e ON e.business_date<=r.period_end
 JOIN accounting_mode m ON m.sku=e.sku AND m.valued
 LEFT JOIN stock_count sc ON e.number=sc.number
 WHERE e.action IN ('ACCEPT','SHIP','RETURN','AUTHORIZE','CONSUME','BUILD','SUPPLY','INSPECT')
 OR (e.action='APPROVE' AND sc.cause IN ('LOSS','OMISSION'))
)
SELECT e.period_end,'DAY' AS reason,e.day::text AS reference FROM expected_days e
 LEFT JOIN close_day d USING(period_end,day)
 WHERE (d.entries,d.turnover) IS DISTINCT FROM (e.entries,e.turnover)
UNION ALL
SELECT e.period_end,'ACCOUNT',e.day::text||' '||e.account FROM close_expected e
 LEFT JOIN close_line l USING(period_end,day,account)
 WHERE (l.debit,l.credit) IS DISTINCT FROM (e.debit,e.credit)
UNION ALL
SELECT coalesce(h.period_end,i.period_end),'SOURCE',coalesce(h.id,i.journal_id)::text
 FROM history h FULL JOIN close_input i ON i.period_end=h.period_end AND i.journal_id=h.id
 WHERE (h.business_date,h.debit,h.credit,h.amount,h.document,h.partner,h.sku,h.serial,h.units,h.event_id,h.settlement_id,h.kind)
 IS DISTINCT FROM (i.business_date,i.debit,i.credit,i.amount,i.document,i.partner,i.sku,i.serial,i.units,i.event_id,i.settlement_id,i.kind)
UNION ALL
SELECT q.period_end,'MISSING',q.number FROM required q LEFT JOIN history h
 ON h.period_end=q.period_end AND h.event_id=q.id AND h.business_date=q.business_date
 GROUP BY q.period_end,q.id,q.number,q.action
 HAVING count(h.id)<CASE WHEN q.action IN ('SHIP','RETURN') THEN 2 WHEN q.action IN ('BUILD','INSPECT') THEN 2 ELSE 1 END
UNION ALL
SELECT period_end,'STOCK',sku||' '||serial FROM quantity q FULL JOIN close_inventory USING(period_end,sku,serial)
 WHERE coalesce(owned,0)<>coalesce(quantity,0) OR quantity<0 OR valuation<0 OR (quantity=0)<>(valuation=0)
UNION ALL
SELECT p.period_end,'PAYMENT',p.id::text FROM payments p LEFT JOIN history h
 ON h.period_end=p.period_end AND h.settlement_id=p.id AND h.business_date=p.business_date AND h.document=p.document
 GROUP BY p.period_end,p.id,p.change
 HAVING coalesce(sum(CASE WHEN h.debit='BANK' THEN h.amount WHEN h.credit='BANK' THEN -h.amount ELSE 0 END),0)<>p.change
UNION ALL
SELECT period_end,'ITEM',document FROM close_items WHERE receivable<0 OR payable<0 OR refund<0
UNION ALL
SELECT t.period_end,'TRIAL',t.code FROM close_trial t WHERE t.balance<>CASE t.code
 WHEN 'BANK' THEN coalesce((SELECT sum(change) FROM payments p WHERE p.period_end=t.period_end),0)
 WHEN 'AR' THEN coalesce((SELECT sum(receivable) FROM close_items i WHERE i.period_end=t.period_end),0)
 WHEN 'AP' THEN -coalesce((SELECT sum(payable) FROM close_items i WHERE i.period_end=t.period_end),0)
 WHEN 'REFUND' THEN -coalesce((SELECT sum(refund) FROM close_items i WHERE i.period_end=t.period_end),0)
 WHEN 'GOODS' THEN coalesce((SELECT sum(valuation) FROM close_inventory v WHERE v.period_end=t.period_end),0)
 ELSE coalesce((SELECT sum(CASE WHEN h.debit=t.code THEN h.amount WHEN h.credit=t.code THEN -h.amount ELSE 0 END) FROM history h WHERE h.period_end=t.period_end),0)
 END OR (t.code='BANK' AND t.balance<0);

ALTER VIEW production_problems RENAME TO prior_production_problems;
CREATE VIEW production_problems AS
 SELECT * FROM prior_production_problems
 UNION ALL
 SELECT s.issued_on,'SUPPLY',s.number
 FROM subcontract_issue s JOIN work_order w USING(number) JOIN bill_material b USING(product)
 JOIN subcontract_balance v ON v.number=s.number
 JOIN logistics_doc d ON d.number=s.document
 LEFT JOIN logistics_event e ON e.number=d.number AND e.action='SUPPLY'
 LEFT JOIN journal j ON j.event_id=e.id AND j.kind='SUPPLY'
 LEFT JOIN production_request p ON p.actor=e.actor AND p.request_key=e.request_key
 WHERE w.state<>'STARTED' OR v.accepted>w.quantity OR v.remaining<0 OR (v.remaining=0)<>(v.accepted=w.quantity)
 OR (d.kind,d.sku,d.quantity,d.partner_id,d.warehouse,d.bin,d.actor)
 IS DISTINCT FROM ('SUPPLY',b.component,w.quantity*b.per_unit,w.partner,w.warehouse,w.bin,e.actor)
 OR (e.sku,e.available,e.business_date,e.warehouse,e.bin)
 IS DISTINCT FROM (d.sku,-d.quantity,s.issued_on,d.warehouse,d.bin)
 OR (j.document,j.sku,j.debit,j.credit,j.amount,j.units,j.business_date,j.actor)
 IS DISTINCT FROM (d.number,d.sku,'WIP','GOODS',s.material,-d.quantity,s.issued_on,d.actor)
 OR (p.payload->>'action',p.payload->>'number',p.result) IS DISTINCT FROM ('SUPPLY',w.number,d.number)
 UNION ALL
 SELECT r.accepted_on,'INSPECT',r.document
 FROM subcontract_receipt r JOIN subcontract_issue s USING(number) JOIN work_order w USING(number)
 JOIN logistics_doc d ON d.number=r.document
 LEFT JOIN logistics_event e ON e.number=d.number AND e.action='INSPECT'
 LEFT JOIN journal j ON j.event_id=e.id AND j.kind='FINISH'
 LEFT JOIN journal f ON f.event_id=e.id AND f.kind='PURCHASE'
 LEFT JOIN production_request p ON p.actor=e.actor AND p.request_key=e.request_key
 WHERE r.accepted_on<s.issued_on OR
 (d.kind,d.sku,d.quantity,d.partner_id,d.warehouse,d.bin,d.actor,d.source)
 IS DISTINCT FROM ('INSPECT',w.product,r.quantity,w.partner,w.warehouse,w.bin,e.actor,s.document)
 OR (e.sku,e.available,e.business_date,e.warehouse,e.bin)
 IS DISTINCT FROM (d.sku,d.quantity,r.accepted_on,d.warehouse,d.bin)
 OR (j.document,j.sku,j.debit,j.credit,j.amount,j.units,j.business_date,j.actor)
 IS DISTINCT FROM (d.number,d.sku,'GOODS','WIP',r.material+r.fee,r.quantity,r.accepted_on,d.actor)
 OR (f.document,f.sku,f.debit,f.credit,f.amount,f.units,f.business_date,f.actor,f.partner)
 IS DISTINCT FROM (d.number,d.sku,'WIP','AP',r.fee,0,r.accepted_on,d.actor,w.partner)
 OR (p.payload->>'action',p.payload->>'number',p.result,(p.payload->>'quantity')::int,(p.payload->>'fee')::bigint)
 IS DISTINCT FROM ('INSPECT',w.number,d.number,r.quantity,r.fee)
 UNION ALL
 SELECT e.business_date,'SUBCONTRACT_LINK',e.number FROM logistics_event e
 WHERE (e.action='SUPPLY' AND NOT EXISTS(SELECT 1 FROM subcontract_issue WHERE document=e.number))
 OR (e.action='INSPECT' AND NOT EXISTS(SELECT 1 FROM subcontract_receipt WHERE document=e.number));

CREATE OR REPLACE VIEW close_problems AS
 SELECT * FROM domestic_close_problems
 UNION ALL
 SELECT r.period_end,p.reason,p.reference FROM close_run r
 JOIN production_problems p ON p.business_date IS NULL OR p.business_date<=r.period_end
 UNION ALL
 SELECT t.period_end,'WIP',t.code FROM close_trial t WHERE t.code='WIP' AND t.balance<>
 (SELECT coalesce(sum(material),0) FROM subcontract_issue WHERE issued_on<=t.period_end)-
 (SELECT coalesce(sum(material),0) FROM subcontract_receipt WHERE accepted_on<=t.period_end);
