-- Historical inputs only. Never join current stock, processed quantity or document state.
WITH bounds AS (
 SELECT ?::date AS first_day,?::date AS cutoff
), history AS (
 SELECT e.*,d.quantity,d.kind
 FROM logistics_event e JOIN logistics_doc d USING(number) CROSS JOIN bounds b
 WHERE e.business_date<=b.cutoff
 AND e.occurred_at < ((b.cutoff+1)::timestamp AT TIME ZONE 'Asia/Tokyo')
), locations AS (
 SELECT warehouse,sku,bin,serial,sum(available) AS free,
 sum(reserved) AS held,sum(isolated) AS isolated,sum(waiting) AS waiting
 FROM history GROUP BY warehouse,sku,bin,serial
), frozen AS (
 SELECT DISTINCT f.warehouse,f.sku,f.bin,f.serial FROM history f
 WHERE f.kind='COUNT' AND f.current_state='FROZEN'
 AND NOT EXISTS(SELECT 1 FROM history x WHERE x.number=f.number AND x.current_state='CLOSED')
), supply AS (
 SELECT l.warehouse,l.sku,
 sum(l.free) FILTER (WHERE f.bin IS NULL) AS sellable,
 sum(l.free) FILTER (WHERE f.bin IS NOT NULL) AS blocked,
 sum(l.held) AS reserved,sum(l.isolated) AS isolated,sum(l.waiting) AS waiting
 FROM locations l LEFT JOIN frozen f USING(warehouse,sku,bin,serial)
 GROUP BY l.warehouse,l.sku
), receipts AS (
 SELECT source,sum(waiting) AS received FROM history WHERE action='RECEIVE' GROUP BY source
), orders AS (
 SELECT p.warehouse,p.sku,sum(p.quantity-coalesce(r.received,0)) AS inbound
 FROM history p LEFT JOIN receipts r ON r.source=p.number
 WHERE p.action='ORDER' GROUP BY p.warehouse,p.sku
), observed AS (
 SELECT warehouse,sku,min(business_date) AS since,
 sum(available+reserved+isolated) FILTER (WHERE business_date<first_day) AS opening
 FROM history CROSS JOIN bounds GROUP BY warehouse,sku
), movements AS (
 SELECT warehouse,sku,business_date AS day,
 sum(available+reserved+isolated) AS delta,
 sum(-reserved) FILTER (WHERE action='SHIP') AS shipped,
 sum(isolated) FILTER (WHERE action='RETURN') AS returned,
 count(*) FILTER (WHERE action='RESERVE' AND current_state='HOLD') AS holds,
 count(*) FILTER (WHERE action='SHORTAGE') AS shortages
 FROM history CROSS JOIN bounds WHERE business_date>=first_day
 GROUP BY warehouse,sku,business_date
), calendar AS (
 SELECT first_day+i AS day FROM bounds,generate_series(0,cutoff-first_day) i
), trend AS (
 SELECT o.warehouse,o.sku,o.since,c.day,
 coalesce(m.shipped,0) AS shipped,coalesce(m.returned,0) AS returned,
 coalesce(m.holds,0) AS holds,coalesce(m.shortages,0) AS shortages,
 coalesce(o.opening,0)+sum(coalesce(m.delta,0)) OVER (PARTITION BY o.warehouse,o.sku ORDER BY c.day) AS stock
 FROM observed o CROSS JOIN calendar c LEFT JOIN movements m USING(warehouse,sku,day)
)
SELECT t.*,coalesce(s.sellable,0) AS sellable,coalesce(s.blocked,0) AS blocked,
 s.reserved,s.isolated,s.waiting,coalesce(o.inbound,0) AS inbound,
 EXISTS(SELECT 1 FROM product_audit a CROSS JOIN bounds b WHERE a.sku=t.sku AND a.operation='RETIRE'
 AND a.occurred_at < ((b.cutoff+1)::timestamp AT TIME ZONE 'Asia/Tokyo')) AS retired
FROM trend t JOIN supply s USING(warehouse,sku) LEFT JOIN orders o USING(warehouse,sku)
ORDER BY warehouse,sku,day
