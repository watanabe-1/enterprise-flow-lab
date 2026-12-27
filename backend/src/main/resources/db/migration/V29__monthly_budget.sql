CREATE TABLE monthly_budget (
 period_start date PRIMARY KEY CHECK(extract(day FROM period_start)=1),
 actor text NOT NULL,
 request_key uuid NOT NULL,
 confirmed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 sales bigint NOT NULL CHECK(sales>=0),
 cost bigint NOT NULL CHECK(cost>=0),
 gain bigint NOT NULL CHECK(gain>=0),
 loss bigint NOT NULL CHECK(loss>=0),
 depr bigint NOT NULL CHECK(depr>=0),
 UNIQUE(actor,request_key)
);

CREATE FUNCTION preserve_budget() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 RAISE EXCEPTION 'Confirmed budgets cannot be changed' USING ERRCODE='23514';
END
$$;
CREATE TRIGGER prevent_budget_revision BEFORE UPDATE OR DELETE ON monthly_budget
 FOR EACH ROW EXECUTE FUNCTION preserve_budget();

CREATE VIEW monthly_budget_line AS
 SELECT b.period_start,b.actor,b.confirmed_at,v.code,v.amount
 FROM monthly_budget b CROSS JOIN LATERAL (VALUES
  ('SALES',b.sales),('COST',b.cost),('GAIN',b.gain),('LOSS',b.loss),('DEPR',b.depr)
 ) v(code,amount);

-- Positive amounts follow the normal side of each income statement account.
CREATE VIEW monthly_actual_line AS
 SELECT date_trunc('month',j.business_date::timestamp)::date AS period_start,
  a.code,j.id,j.document,j.business_date,j.kind,j.debit,j.credit,
  CASE WHEN (a.code=j.credit)=(a.code IN ('SALES','GAIN')) THEN j.amount ELSE -j.amount END AS amount
 FROM journal j JOIN ledger_account a ON a.code IN (j.debit,j.credit)
 WHERE a.code IN ('SALES','COST','GAIN','LOSS','DEPR');
