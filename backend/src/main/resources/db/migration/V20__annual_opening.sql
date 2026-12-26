CREATE TABLE annual_opening (
 period_end date NOT NULL REFERENCES close_run(period_end) CHECK(extract(month FROM period_end)=12),
 code text NOT NULL CHECK(code IN ('AR','AP','GOODS','BANK','REFUND','RETAINED')),
 balance numeric(38,0) NOT NULL,
 recorded_by text NOT NULL,
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(period_end,code)
);

-- Permanent accounts retain their debit-positive sign. Cumulative profit is a credit.
CREATE VIEW annual_expected AS
 SELECT period_end,CASE WHEN code IN ('SALES','GAIN','COST','LOSS') THEN 'RETAINED' ELSE code END AS account,
 sum(balance) AS ending
 FROM close_trial WHERE extract(month FROM period_end)=12
 GROUP BY period_end,2;
