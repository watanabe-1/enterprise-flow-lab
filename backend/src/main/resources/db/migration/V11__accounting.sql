CREATE TABLE accounting_mode (
 sku varchar(32) PRIMARY KEY REFERENCES product(sku) ON DELETE CASCADE,
 valued boolean NOT NULL
);
INSERT INTO accounting_mode SELECT DISTINCT sku,false FROM logistics_doc
 WHERE kind IN ('ORDER','RECEIPT','SALE','SHIPMENT','RETURN','ADJUSTMENT')
 UNION SELECT sku,false FROM inventory_balance WHERE available+reserved+isolated+waiting>0;

CREATE TABLE trade_price (
 number text PRIMARY KEY REFERENCES logistics_doc(number),
 unit_price bigint NOT NULL CHECK(unit_price BETWEEN 1 AND 100000000)
);

CREATE TABLE accounting_period (
 singleton boolean PRIMARY KEY DEFAULT true CHECK(singleton),
 closed_through date NOT NULL
);
INSERT INTO accounting_period(closed_through) VALUES ('1970-01-01');

CREATE TABLE settlement (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 actor text NOT NULL,
 request_key uuid NOT NULL,
 action text NOT NULL CHECK(action IN ('COLLECT','PAY','REVERSE')),
 document text NOT NULL REFERENCES logistics_doc(number),
 amount bigint NOT NULL CHECK(amount>0),
 original bigint UNIQUE REFERENCES settlement(id),
 business_date date NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(actor,request_key),
 CHECK((action='REVERSE')=(original IS NOT NULL))
);

CREATE TABLE ledger_account (
 code text PRIMARY KEY,
 name text NOT NULL UNIQUE
);
INSERT INTO ledger_account VALUES ('BANK','普通預金'),('AR','売掛金'),('GOODS','商品'),('AP','買掛金'),
 ('REFUND','返金債務'),('SALES','売上'),('COST','売上原価'),('LOSS','棚卸減耗'),('GAIN','棚卸益');

CREATE TABLE journal (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 event_id bigint REFERENCES logistics_event(id),
 settlement_id bigint REFERENCES settlement(id),
 kind text NOT NULL,
 document text NOT NULL REFERENCES logistics_doc(number),
 sku varchar(32) NOT NULL REFERENCES product(sku),
 serial text NOT NULL,
 partner text,
 business_date date NOT NULL,
 actor text NOT NULL,
 debit text NOT NULL REFERENCES ledger_account(code),
 credit text NOT NULL REFERENCES ledger_account(code),
 amount bigint NOT NULL CHECK(amount>0),
 units bigint NOT NULL,
 CHECK(debit<>credit),
 CHECK((units>0)=(debit='GOODS') AND (units<0)=(credit='GOODS')),
 CHECK(num_nonnulls(event_id,settlement_id)=1),
 UNIQUE(event_id,kind), UNIQUE(settlement_id,kind)
);
CREATE INDEX journal_item ON journal(sku,serial);
CREATE INDEX journal_document ON journal(document);
CREATE VIEW account_balances AS
 SELECT a.code,a.name,coalesce(sum(CASE WHEN j.debit=a.code THEN j.amount ELSE -j.amount END),0) AS balance
 FROM ledger_account a LEFT JOIN journal j ON a.code IN (j.debit,j.credit)
 GROUP BY a.code,a.name;
CREATE VIEW open_items AS
 SELECT document, partner,sku,serial,CASE WHEN bool_or(kind='PURCHASE') THEN 'AP' ELSE 'AR' END AS account,
 sum(CASE WHEN debit='AR' OR credit='AP' THEN amount
          WHEN credit='AR' OR debit='AP' THEN -amount ELSE 0 END) AS outstanding,
 sum(CASE WHEN credit='REFUND' THEN amount WHEN debit='REFUND' THEN -amount ELSE 0 END) AS refund
 FROM journal WHERE partner IS NOT NULL GROUP BY document,partner,sku,serial;
CREATE VIEW stock_value AS
 SELECT sku,serial,sum(units) AS quantity,sum(CASE WHEN debit='GOODS' THEN amount ELSE -amount END) AS valuation
 FROM journal WHERE units<>0 GROUP BY sku,serial;
