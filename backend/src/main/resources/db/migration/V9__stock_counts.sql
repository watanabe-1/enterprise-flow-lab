ALTER TABLE logistics_doc DROP CONSTRAINT logistics_doc_kind_check;
ALTER TABLE logistics_doc ADD CONSTRAINT logistics_doc_kind_check
 CHECK(kind IN ('ORDER','RECEIPT','SALE','SHIPMENT','RETURN','ADJUSTMENT','COUNT'));
CREATE SEQUENCE stock_count_number;
CREATE TABLE stock_count (
 number text PRIMARY KEY REFERENCES logistics_doc(number) ON DELETE CASCADE,
 batch text NOT NULL,
 origin text NOT NULL CHECK(origin IN ('SHORTAGE','SPOT','CYCLE')),
 warehouse varchar(32) NOT NULL,
 bin varchar(32) NOT NULL,
 sku varchar(32) NOT NULL,
 serial text NOT NULL,
 baseline bigint NOT NULL CHECK (baseline >= 0),
 found integer CHECK(found>=0),
 counted bigint CHECK(counted>=0),
 recounted bigint CHECK(recounted>=0),
 cause text CHECK(cause IN ('LOSS','MISPLACED','DAMAGE','OMISSION','FALSE_ALARM','UNKNOWN','MATCH')),
 evidence text,
 proposal_by text,
 paired text REFERENCES stock_count(number),
 approved_by text CHECK (approved_by IS DISTINCT FROM proposal_by OR approved_by IS NULL),
 closed_at timestamptz,
 FOREIGN KEY(warehouse,bin,sku,serial) REFERENCES inventory_balance(warehouse,bin,sku,serial)
);
CREATE UNIQUE INDEX frozen_target ON stock_count(warehouse,bin,sku,serial) WHERE closed_at IS NULL;
CREATE INDEX count_batch ON stock_count(batch);
