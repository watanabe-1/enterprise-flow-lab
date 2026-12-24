-- One row per mismatch. Opening stock is zero in the lab.
WITH ledger AS (
  SELECT warehouse, bin, sku, serial,
         sum(waiting) AS waiting, sum(isolated) AS isolated,
         sum(available) AS available, sum(reserved) AS reserved
    FROM logistics_event
   GROUP BY warehouse, bin, sku, serial
), allocations AS (
  SELECT warehouse, bin, sku, serial, sum(quantity) AS held
    FROM logistics_doc
   WHERE kind = 'SALE' AND state IN ('RESERVED','PICKED','PACKED')
   GROUP BY warehouse, bin, sku, serial
)
SELECT warehouse, bin, sku, serial,
       coalesce(b.waiting,0) - coalesce(l.waiting,0) AS waiting_gap,
       coalesce(b.isolated,0) - coalesce(l.isolated,0) AS isolated_gap,
       coalesce(b.available,0) - coalesce(l.available,0) AS available_gap,
       coalesce(b.reserved,0) - coalesce(l.reserved,0) AS reserved_gap,
       coalesce(b.reserved,0) - coalesce(a.held,0) AS allocation_gap
  FROM inventory_balance b
  FULL JOIN ledger l USING (warehouse, bin, sku, serial)
  FULL JOIN allocations a USING (warehouse, bin, sku, serial)
 WHERE coalesce(b.waiting,0) <> coalesce(l.waiting,0)
    OR coalesce(b.isolated,0) <> coalesce(l.isolated,0)
    OR coalesce(b.available,0) <> coalesce(l.available,0)
    OR coalesce(b.reserved,0) <> coalesce(l.reserved,0)
    OR coalesce(b.reserved,0) <> coalesce(a.held,0)
 ORDER BY warehouse, bin, sku, serial;
