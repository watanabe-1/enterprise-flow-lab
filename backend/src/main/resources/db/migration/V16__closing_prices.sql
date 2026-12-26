-- A missing split refund can leave two return lines and a balanced trial.
-- Compare the entire gross amount to the agreed price on the source document.
ALTER VIEW close_problems RENAME TO close_book_problems;
CREATE VIEW close_problems AS
 SELECT * FROM close_book_problems
 UNION ALL
 SELECT r.period_end,'PRICE',d.number FROM close_run r
 JOIN logistics_event e ON e.business_date<=r.period_end
 JOIN accounting_mode m ON m.sku=e.sku AND m.valued
 JOIN logistics_doc d ON d.number=e.number
 JOIN logistics_doc origin ON origin.number=d.source
 LEFT JOIN trade_price p ON p.number=CASE WHEN e.action='RETURN' THEN origin.source ELSE d.source END
 LEFT JOIN close_input i ON i.period_end=r.period_end AND i.event_id=e.id
 WHERE e.action IN ('ACCEPT','SHIP','RETURN')
 GROUP BY r.period_end,d.number,d.quantity,e.id,e.action,p.unit_price
 HAVING p.unit_price IS NULL OR d.quantity::numeric*p.unit_price<>coalesce(sum(i.amount)
 FILTER (WHERE CASE e.action WHEN 'ACCEPT' THEN i.kind='PURCHASE' AND i.credit='AP'
 WHEN 'SHIP' THEN i.kind='SALE' AND i.debit='AR'
 ELSE i.kind IN ('RETURN','REFUND') AND i.debit='SALES' END),0);
