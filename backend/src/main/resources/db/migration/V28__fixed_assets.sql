INSERT INTO ledger_account VALUES ('FIXED','固定資産'),('DEPR','減価償却費');
ALTER TABLE annual_opening DROP CONSTRAINT annual_opening_code_check;
ALTER TABLE annual_opening ADD CONSTRAINT annual_opening_code_check
 CHECK(code IN ('AR','AP','GOODS','BANK','REFUND','RETAINED','WIP','FIXED'));

CREATE OR REPLACE FUNCTION capture_close_accounts() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO close_account(period_end,code,name)
 SELECT NEW.period_end,a.code,a.name FROM ledger_account a
 WHERE a.code NOT IN ('WIP','FIXED','DEPR') OR EXISTS(
   SELECT 1 FROM journal WHERE business_date<=NEW.period_end AND a.code IN (debit,credit));
 RETURN NEW;
END;
$$;

CREATE OR REPLACE VIEW annual_expected AS
 SELECT period_end,CASE WHEN code IN ('SALES','GAIN','COST','LOSS','DEPR') THEN 'RETAINED' ELSE code END AS account,
 sum(balance) AS ending
 FROM close_trial WHERE extract(month FROM period_end)=12
 GROUP BY period_end,2;

ALTER TABLE logistics_doc DROP CONSTRAINT logistics_doc_kind_check;
ALTER TABLE logistics_doc ADD CONSTRAINT logistics_doc_kind_check
 CHECK(kind IN ('ORDER','RECEIPT','SALE','SHIPMENT','RETURN','ADJUSTMENT','COUNT','BUILD','SUPPLY','INSPECT','CAPITALIZE'));

CREATE SEQUENCE fixed_asset_number;
CREATE TABLE fixed_asset (
 number text PRIMARY KEY REFERENCES logistics_doc,
 event_id bigint NOT NULL UNIQUE REFERENCES logistics_event,
 cost bigint NOT NULL CHECK(cost>0),
 acquired_on date NOT NULL,
 started_on date CHECK(started_on>=acquired_on),
 months integer CHECK(months BETWEEN 1 AND 600 AND months<=cost),
 CHECK((months IS NULL)=(started_on IS NULL))
);
CREATE TABLE asset_request (
 actor text NOT NULL,
 request_key uuid NOT NULL,
 payload jsonb NOT NULL,
 number text NOT NULL REFERENCES fixed_asset,
 PRIMARY KEY(actor,request_key)
);

-- The source of each write-down is the original transfer. Keep all other event keys unique.
ALTER TABLE journal DROP CONSTRAINT journal_event_id_kind_key;
CREATE UNIQUE INDEX journal_single_event ON journal(event_id,kind) WHERE kind<>'DEPRECIATION';
CREATE UNIQUE INDEX journal_asset_month ON journal(document,date_trunc('month',business_date::timestamp))
 WHERE kind='DEPRECIATION';

CREATE VIEW depreciation_schedule AS
 SELECT a.number,a.event_id,d.sku,
 (date_trunc('month',a.started_on::timestamp)+make_interval(months=>n))::date-1 AS period_end,
 (floor(a.cost::numeric*n/a.months)-floor(a.cost::numeric*(n-1)/a.months))::bigint AS amount
 FROM fixed_asset a JOIN logistics_doc d USING(number)
 CROSS JOIN LATERAL generate_series(1,a.months) n;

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
 WHEN e.action IN ('SHIP','RETURN','APPROVE','TRANSFER_IN','AUTHORIZE','CONSUME','BUILD','SUPPLY','INSPECT','CAPITALIZE') THEN e.available+e.isolated+e.reserved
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
 WHERE e.action IN ('ACCEPT','SHIP','RETURN','AUTHORIZE','CONSUME','BUILD','SUPPLY','INSPECT','CAPITALIZE')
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

ALTER VIEW close_problems RENAME TO pre_asset_problems;
CREATE VIEW close_problems AS
 SELECT * FROM pre_asset_problems
 UNION ALL
 SELECT r.period_end,'ASSET',a.number FROM close_run r JOIN fixed_asset a ON a.acquired_on<=r.period_end
 JOIN logistics_doc d ON d.number=a.number JOIN logistics_event e ON e.id=a.event_id
 LEFT JOIN journal j ON j.event_id=e.id AND j.kind='CAPITALIZE'
 WHERE (j.document,j.amount,j.business_date,j.debit,j.credit,j.units,j.sku,e.number,e.business_date,e.action,e.available,e.sku)
 IS DISTINCT FROM (a.number,a.cost,a.acquired_on,'FIXED','GOODS',-1,d.sku,a.number,a.acquired_on,'CAPITALIZE',-1,d.sku)
 OR (d.kind,d.quantity,d.warehouse,d.bin,d.actor) IS DISTINCT FROM ('CAPITALIZE',1,e.warehouse,e.bin,e.actor)
 OR NOT EXISTS(SELECT 1 FROM asset_request q WHERE q.actor=e.actor AND q.request_key=e.request_key
   AND q.number=a.number AND q.payload->>'action'='ACQUIRE' AND q.payload->>'sku'=d.sku
   AND q.payload->>'warehouse'=d.warehouse AND q.payload->>'bin'=d.bin)
 UNION ALL
 SELECT r.period_end,'ASSET',e.number FROM close_run r JOIN logistics_event e ON e.business_date<=r.period_end
 WHERE e.action='CAPITALIZE' AND NOT EXISTS(SELECT 1 FROM fixed_asset a WHERE a.event_id=e.id)
 UNION ALL
 SELECT r.period_end,'ASSET',a.number FROM close_run r JOIN fixed_asset a ON a.started_on<=r.period_end
 WHERE NOT EXISTS(SELECT 1 FROM asset_request q WHERE q.number=a.number AND q.payload->>'action'='START'
   AND q.payload->>'number'=a.number AND (q.payload->>'months')::int=a.months)
 UNION ALL
 SELECT r.period_end,'DEPRECIATION',coalesce(s.number,j.document)
 FROM depreciation_schedule s FULL JOIN (SELECT * FROM journal WHERE kind='DEPRECIATION') j
 ON j.document=s.number AND j.business_date=s.period_end
 JOIN close_run r ON coalesce(s.period_end,j.business_date)<=r.period_end
 WHERE s.number IS NULL OR (j.amount,j.event_id,j.sku,j.debit,j.credit,j.units)
 IS DISTINCT FROM (s.amount,s.event_id,s.sku,'DEPR','FIXED',0)
 UNION ALL
 SELECT t.period_end,'FIXED',t.code FROM close_trial t WHERE t.code='FIXED' AND t.balance<>
 (SELECT coalesce(sum(cost),0) FROM fixed_asset WHERE acquired_on<=t.period_end)-
 (SELECT coalesce(sum(amount),0) FROM depreciation_schedule WHERE period_end<=t.period_end);
