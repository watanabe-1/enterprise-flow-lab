CREATE TABLE import_contract (
 order_no text PRIMARY KEY REFERENCES logistics_doc(number),
 usd numeric(10,2) NOT NULL CHECK(usd>0),
 rate numeric(10,2) NOT NULL CHECK(rate>0)
);
CREATE TABLE import_payment (
 receipt text PRIMARY KEY REFERENCES logistics_doc(number),
 payment bigint UNIQUE NOT NULL REFERENCES settlement(id),
 rate numeric(10,2) NOT NULL CHECK(rate>0),
 booked bigint NOT NULL CHECK(booked>0)
);

ALTER TABLE logistics_doc DROP CONSTRAINT logistics_doc_kind_check;
ALTER TABLE logistics_doc ADD CONSTRAINT logistics_doc_kind_check
 CHECK(kind IN ('ORDER','RECEIPT','SALE','SHIPMENT','RETURN','ADJUSTMENT','COUNT','BUILD'));

CREATE TABLE bill_material (
 product varchar(32) PRIMARY KEY REFERENCES product(sku),
 component varchar(32) NOT NULL REFERENCES product(sku),
 per_unit integer NOT NULL CHECK(per_unit>0),
 standard bigint NOT NULL CHECK(standard>0),
 CHECK(product<>component)
);
CREATE SEQUENCE work_order_number;
CREATE TABLE work_order (
 number text PRIMARY KEY,
 product varchar(32) NOT NULL REFERENCES bill_material(product),
 quantity integer NOT NULL CHECK(quantity>0),
 partner varchar(32) NOT NULL REFERENCES partner(id),
 warehouse varchar(32) NOT NULL,
 bin varchar(32) NOT NULL,
 FOREIGN KEY(warehouse,bin) REFERENCES shelf,
 state text NOT NULL CHECK(state IN ('PLANNED','STARTED','DONE')),
 material bigint CHECK(material>0),
 labor bigint CHECK(labor>0),
 overhead bigint CHECK(overhead>0),
 CHECK((state='DONE' AND num_nonnulls(material,labor,overhead)=3)
    OR (state<>'DONE' AND num_nonnulls(material,labor,overhead)=0))
);
CREATE TABLE production_request (
 actor text NOT NULL,
 request_key uuid NOT NULL,
 payload jsonb NOT NULL,
 result text NOT NULL,
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(actor,request_key)
);

-- Retain the V14 controls, adding both sides of the production movement.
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
 WHEN e.action IN ('SHIP','RETURN','APPROVE','TRANSFER_IN','AUTHORIZE','CONSUME','BUILD') THEN e.available+e.isolated+e.reserved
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
 WHERE e.action IN ('ACCEPT','SHIP','RETURN','AUTHORIZE','CONSUME','BUILD')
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
 HAVING count(h.id)<CASE WHEN q.action IN ('SHIP','RETURN') THEN 2 WHEN q.action='BUILD' THEN 2 ELSE 1 END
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
