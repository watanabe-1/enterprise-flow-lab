CREATE TABLE product_audit (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku varchar(32) NOT NULL REFERENCES product(sku),
    actor text NOT NULL CHECK (btrim(actor) <> ''),
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    operation text NOT NULL CHECK (operation IN ('CREATE','RENAME','RETIRE')),
    before_data jsonb,
    after_data jsonb NOT NULL,
    CHECK ((operation = 'CREATE') = (before_data IS NULL))
);

CREATE INDEX product_audit_history ON product_audit(sku, id);
