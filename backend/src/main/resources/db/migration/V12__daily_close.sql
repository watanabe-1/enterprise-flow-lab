CREATE TABLE close_run (
 period_end date PRIMARY KEY CHECK(extract(day FROM period_end+1)=1),
 started_by text NOT NULL,
 started_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE close_input (
 period_end date NOT NULL REFERENCES close_run,
 journal_id bigint NOT NULL,
 business_date date NOT NULL CHECK(business_date<=period_end),
 debit text NOT NULL REFERENCES ledger_account,
 credit text NOT NULL REFERENCES ledger_account,
 amount bigint NOT NULL CHECK(amount>0),
 document text NOT NULL,
 partner text,
 sku text NOT NULL,
 serial text NOT NULL,
 units bigint NOT NULL,
 event_id bigint,
 settlement_id bigint,
 kind text NOT NULL,
 PRIMARY KEY(period_end,journal_id)
);
CREATE INDEX close_input_day ON close_input(period_end,business_date);
CREATE TABLE close_day (
 period_end date NOT NULL REFERENCES close_run,
 day date NOT NULL CHECK(day<=period_end AND day>=date_trunc('month',period_end::timestamp)::date),
 entries bigint NOT NULL CHECK(entries>=0),
 turnover numeric(38,0) NOT NULL CHECK(turnover>=0),
 completed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(period_end,day)
);
CREATE TABLE close_line (
 period_end date NOT NULL,
 day date NOT NULL,
 account text NOT NULL REFERENCES ledger_account,
 debit numeric(38,0) NOT NULL CHECK(debit>=0),
 credit numeric(38,0) NOT NULL CHECK(credit>=0),
 PRIMARY KEY(period_end,day,account),
 FOREIGN KEY(period_end,day) REFERENCES close_day
);
