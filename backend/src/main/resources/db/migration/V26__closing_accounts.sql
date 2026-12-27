-- Capture the chart once per run, including accounts with no entries.
CREATE TABLE close_account (
 period_end date NOT NULL REFERENCES close_run ON DELETE CASCADE,
 code text NOT NULL REFERENCES ledger_account,
 name text NOT NULL,
 PRIMARY KEY(period_end,code)
);

-- Up to V25 every run used the same chart. Preserve the names visible at upgrade.
INSERT INTO close_account(period_end,code,name)
 SELECT r.period_end,a.code,a.name FROM close_run r CROSS JOIN ledger_account a;

CREATE FUNCTION capture_close_accounts() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO close_account(period_end,code,name)
 SELECT NEW.period_end,code,name FROM ledger_account;
 RETURN NEW;
END;
$$;
CREATE TRIGGER freeze_close_accounts AFTER INSERT ON close_run
 FOR EACH ROW EXECUTE FUNCTION capture_close_accounts();

ALTER TABLE close_input
 ADD FOREIGN KEY(period_end,debit) REFERENCES close_account(period_end,code),
 ADD FOREIGN KEY(period_end,credit) REFERENCES close_account(period_end,code);
ALTER TABLE close_line ADD FOREIGN KEY(period_end,account) REFERENCES close_account(period_end,code);

CREATE OR REPLACE VIEW close_trial AS
 WITH opening AS (
  SELECT a.period_end,a.code,coalesce(sum(CASE WHEN i.debit=a.code THEN i.amount ELSE -i.amount END),0) AS carry
  FROM close_account a
  LEFT JOIN close_input i ON i.period_end=a.period_end AND a.code IN (i.debit,i.credit)
   AND i.business_date < date_trunc('month',a.period_end::timestamp)::date
  GROUP BY a.period_end,a.code
 )
 SELECT o.period_end,o.code,o.carry,coalesce(sum(l.debit),0) AS debit,
 coalesce(sum(l.credit),0) AS credit,o.carry+coalesce(sum(l.debit-l.credit),0) AS balance
 FROM opening o LEFT JOIN close_line l ON l.period_end=o.period_end AND l.account=o.code
 GROUP BY o.period_end,o.code,o.carry;

CREATE OR REPLACE VIEW close_expected AS
 SELECT a.period_end,g.day::date AS day,a.code AS account,
 count(j.id) FILTER (WHERE j.debit=a.code) AS entries,
 coalesce(sum(j.amount) FILTER (WHERE j.debit=a.code),0) AS debit,
 coalesce(sum(j.amount) FILTER (WHERE j.credit=a.code),0) AS credit
 FROM close_account a
 CROSS JOIN LATERAL generate_series(date_trunc('month',a.period_end::timestamp),a.period_end::timestamp,interval '1 day') g(day)
 LEFT JOIN journal j ON j.business_date=g.day::date AND a.code IN (j.debit,j.credit)
 GROUP BY a.period_end,g.day,a.code;
