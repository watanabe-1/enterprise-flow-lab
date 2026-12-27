-- Separate cumulative submissions for the simulated subsidiary. A correction adds a revision.
CREATE TABLE subsidiary_return (
 period_end date NOT NULL REFERENCES close_run,
 document text NOT NULL,
 revision integer NOT NULL CHECK(revision>0),
 purchase bigint NOT NULL CHECK(purchase>=0),
 paid bigint NOT NULL CHECK(paid BETWEEN 0 AND purchase),
 resale bigint NOT NULL CHECK(resale>=paid),
 actor text NOT NULL,
 request_key uuid NOT NULL,
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(period_end,document,revision),
 UNIQUE(actor,request_key),
 CHECK(purchase>0 OR resale=0)
);

CREATE VIEW subsidiary_latest AS
 SELECT * FROM (
  SELECT DISTINCT ON (period_end,document) * FROM subsidiary_return
  ORDER BY period_end,document,revision DESC
 ) current_report WHERE purchase>0;

-- The subsidiary has sold all goods externally for cash. It has no other activity in this exercise.
CREATE VIEW subsidiary_journal AS
 SELECT s.period_end,s.document,s.revision,j.debit,j.credit,j.amount FROM subsidiary_latest s
 CROSS JOIN LATERAL (VALUES ('COST','AP',s.purchase),('AP','BANK',s.paid),('BANK','SALES',s.resale))
 j(debit,credit,amount) WHERE j.amount>0;

CREATE VIEW intercompany_match AS
 WITH parent AS (
  SELECT i.period_end,i.document,
   sum(CASE WHEN i.credit='SALES' THEN i.amount WHEN i.debit='SALES' THEN -i.amount ELSE 0 END) AS sales,
   sum(CASE WHEN i.debit='AR' THEN i.amount WHEN i.credit='AR' THEN -i.amount ELSE 0 END) AS ar,
   sum(CASE WHEN i.credit='REFUND' THEN i.amount WHEN i.debit='REFUND' THEN -i.amount ELSE 0 END) AS refund,
   bool_or('AP' IN (i.debit,i.credit)) AS reverse_trade
  FROM close_input i WHERE i.partner='HOKA' GROUP BY i.period_end,i.document
 ), active AS (
  SELECT * FROM parent WHERE sales<>0 OR ar<>0 OR refund<>0 OR reverse_trade
 )
 SELECT period_end,document,p.sales,p.ar,s.purchase,s.purchase-s.paid AS ap,
 CASE WHEN p.reverse_trade OR p.refund<>0 THEN 'UNSUPPORTED'
      WHEN p.sales IS NULL THEN 'MISSING_PARENT'
      WHEN s.purchase IS NULL THEN 'MISSING_SUB'
      WHEN p.sales<>s.purchase THEN 'VALUE'
      WHEN p.ar<>s.purchase-s.paid THEN 'BALANCE'
      ELSE 'MATCH' END AS status
 FROM active p FULL JOIN subsidiary_latest s USING(period_end,document);

CREATE VIEW consolidated_trial AS
 WITH elimination AS (
  SELECT period_end,sum(sales) AS sales,sum(ar) AS ar FROM intercompany_match
  GROUP BY period_end HAVING bool_and(status='MATCH')
 ), balances AS (
  SELECT t.period_end,t.code,a.name,t.balance AS parent,
    coalesce(sum(CASE WHEN j.debit=t.code THEN j.amount ELSE -j.amount END),0) AS subsidiary,
    CASE t.code WHEN 'SALES' THEN e.sales WHEN 'COST' THEN -e.sales
     WHEN 'AR' THEN -e.ar WHEN 'AP' THEN e.ar ELSE 0 END AS adjustment
  FROM close_trial t JOIN close_account a USING(period_end,code)
  JOIN close_run r USING(period_end) JOIN elimination e USING(period_end)
  LEFT JOIN subsidiary_journal j ON j.period_end=t.period_end AND t.code IN (j.debit,j.credit)
  WHERE r.approved_at IS NOT NULL
  GROUP BY t.period_end,t.code,a.name,t.balance,e.sales,e.ar
 )
 SELECT *,parent+subsidiary+adjustment AS consolidated FROM balances;
