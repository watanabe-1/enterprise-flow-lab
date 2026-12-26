ALTER TABLE close_run ADD COLUMN approved_by text, ADD COLUMN approved_at timestamptz,
 ADD CHECK ((approved_by IS NULL)=(approved_at IS NULL) AND approved_by IS DISTINCT FROM started_by);

CREATE TABLE close_attempt(
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 period_end date NOT NULL REFERENCES close_run,
 actor text NOT NULL,
 started_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 finished_at timestamptz,
 outcome text NOT NULL DEFAULT 'RUNNING' CHECK(outcome IN ('RUNNING','INTERRUPTED','FAILED','REVIEW')),
 CHECK ((outcome='RUNNING')=(finished_at IS NULL))
);
CREATE UNIQUE INDEX single_running ON close_attempt(period_end) WHERE outcome='RUNNING';

CREATE FUNCTION check_open_date() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE cutoff date;
BEGIN
 SELECT closed_through INTO STRICT cutoff FROM accounting_period WHERE singleton FOR UPDATE;
 IF (TG_OP <> 'INSERT' AND OLD.business_date <= cutoff)
 OR (TG_OP <> 'DELETE' AND NEW.business_date <= cutoff) THEN
   RAISE EXCEPTION 'Period already closed' USING ERRCODE='23514';
 END IF;
 IF TG_OP='DELETE' THEN RETURN OLD; END IF;
 RETURN NEW;
END
$$;
CREATE TRIGGER journal_date BEFORE INSERT OR UPDATE OR DELETE ON journal FOR EACH ROW EXECUTE FUNCTION check_open_date();
CREATE TRIGGER settlement_date BEFORE INSERT OR UPDATE OR DELETE ON settlement FOR EACH ROW EXECUTE FUNCTION check_open_date();
