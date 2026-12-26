-- Signed opening balance plus daily movements, one row per account.
CREATE VIEW close_trial AS
 WITH opening AS (
  SELECT r.period_end,a.code,coalesce(sum(CASE WHEN i.debit=a.code THEN i.amount ELSE -i.amount END),0) AS carry
  FROM close_run r CROSS JOIN ledger_account a
  LEFT JOIN close_input i ON i.period_end=r.period_end AND a.code IN (i.debit,i.credit)
   AND i.business_date < date_trunc('month',r.period_end::timestamp)::date
  GROUP BY r.period_end,a.code
 )
 SELECT o.period_end,o.code,o.carry,coalesce(sum(l.debit),0) AS debit,
 coalesce(sum(l.credit),0) AS credit,o.carry+coalesce(sum(l.debit-l.credit),0) AS balance
 FROM opening o LEFT JOIN close_line l ON l.period_end=o.period_end AND l.account=o.code
 GROUP BY o.period_end,o.code,o.carry;

CREATE VIEW close_items AS
 SELECT period_end,document,partner,sku,
 sum(CASE WHEN debit='AR' THEN amount WHEN credit='AR' THEN -amount ELSE 0 END) AS receivable,
 sum(CASE WHEN credit='AP' THEN amount WHEN debit='AP' THEN -amount ELSE 0 END) AS payable,
 sum(CASE WHEN credit='REFUND' THEN amount WHEN debit='REFUND' THEN -amount ELSE 0 END) AS refund
 FROM close_input WHERE partner IS NOT NULL
 GROUP BY period_end,document,partner,sku;

CREATE VIEW close_inventory AS
 SELECT period_end,sku,serial,sum(units) AS quantity,
 sum(CASE WHEN debit='GOODS' THEN amount ELSE -amount END) AS valuation
 FROM close_input WHERE units<>0 GROUP BY period_end,sku,serial;

-- Independent one-pass recomputation directly from source journals.
CREATE VIEW close_expected AS
 SELECT r.period_end,g.day::date AS day,a.code AS account,
 count(j.id) FILTER (WHERE j.debit=a.code) AS entries,
 coalesce(sum(j.amount) FILTER (WHERE j.debit=a.code),0) AS debit,
 coalesce(sum(j.amount) FILTER (WHERE j.credit=a.code),0) AS credit
 FROM close_run r CROSS JOIN ledger_account a
 CROSS JOIN LATERAL generate_series(date_trunc('month',r.period_end::timestamp),r.period_end::timestamp,interval '1 day') g(day)
 LEFT JOIN journal j ON j.business_date=g.day::date AND a.code IN (j.debit,j.credit)
 GROUP BY r.period_end,g.day,a.code;
