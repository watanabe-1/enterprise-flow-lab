-- All checks are read-only. Any returned row needs investigation.
WITH owned AS (
 SELECT e.sku,e.serial,sum(CASE WHEN e.action='ACCEPT' THEN d.quantity
 WHEN e.action IN ('SHIP','RETURN','APPROVE','TRANSFER_IN','AUTHORIZE','CONSUME','BUILD','SUPPLY','INSPECT','CAPITALIZE') THEN e.available+e.isolated+e.reserved
 ELSE 0 END) AS quantity
 FROM logistics_event e JOIN accounting_mode m ON e.sku=m.sku AND m.valued
 JOIN logistics_doc d USING(number)
 GROUP BY e.sku,e.serial
), trial AS (
 SELECT sum(greatest(balance,0)) AS debit,sum(greatest(-balance,0)) AS credit,
 sum(balance) FILTER(WHERE code='AR') AS ar,
 -sum(balance) FILTER(WHERE code='AP') AS ap,
 -sum(balance) FILTER(WHERE code='REFUND') AS refund,
 sum(balance) FILTER(WHERE code='GOODS') AS goods,
 sum(balance) FILTER(WHERE code='BANK') AS bank FROM account_balances
), cash AS (
 SELECT coalesce(sum(CASE WHEN coalesce(o.action,s.action) IN ('PAY','REPAY') THEN -1 ELSE 1 END
 *CASE WHEN s.original IS NULL THEN s.amount ELSE -s.amount END),0) AS net
 FROM settlement s LEFT JOIN settlement o ON o.id=s.original
)
SELECT 'balances' AS problem FROM trial,cash
 WHERE debit<>credit OR bank<>net OR bank<0 OR goods<>coalesce((SELECT sum(valuation) FROM stock_value),0)
 OR ar<>coalesce((SELECT sum(outstanding) FROM open_items WHERE account='AR'),0)
 OR ap<>coalesce((SELECT sum(outstanding) FROM open_items WHERE account='AP'),0)
 OR refund<>coalesce((SELECT sum(refund) FROM open_items),0)
UNION ALL SELECT 'stock '||sku||' '||serial FROM owned o FULL JOIN stock_value v USING(sku,serial)
 WHERE coalesce(o.quantity,0)<>coalesce(v.quantity,0) OR v.valuation<0 OR v.quantity<0
 OR (v.quantity=0)<>(v.valuation=0)
UNION ALL SELECT 'item '||document FROM open_items WHERE outstanding<0 OR refund<0
UNION ALL SELECT 'missing '||e.number FROM logistics_event e JOIN accounting_mode m USING(sku)
 LEFT JOIN journal j ON j.event_id=e.id
 WHERE m.valued AND e.action IN ('ACCEPT','SHIP','RETURN','CONSUME','BUILD','SUPPLY','INSPECT','CAPITALIZE')
 GROUP BY e.id HAVING count(j.id)<CASE WHEN e.action IN ('ACCEPT','CONSUME','SUPPLY','CAPITALIZE') THEN 1 ELSE 2 END
UNION ALL SELECT reason||' '||reference FROM production_problems;
