CREATE SEQUENCE gr_number;
CREATE SEQUENCE gi_number;
CREATE SEQUENCE logistics_number;

CREATE TABLE logistics_doc (
    number text PRIMARY KEY,
    kind text NOT NULL CHECK(kind IN ('ORDER','RECEIPT','SALE','SHIPMENT','RETURN','ADJUSTMENT')),
    source text REFERENCES logistics_doc(number),
    request_no text UNIQUE REFERENCES purchase_request(number),
    actor text NOT NULL,
    partner_id varchar(32) REFERENCES partner(id),
    warehouse varchar(32) NOT NULL,
    bin varchar(32) NOT NULL,
    sku varchar(32) NOT NULL REFERENCES product(sku),
    serial text NOT NULL DEFAULT '',
    quantity integer NOT NULL CHECK(quantity > 0 OR (kind='ADJUSTMENT' AND quantity < 0)),
    processed integer NOT NULL DEFAULT 0 CHECK(processed BETWEEN 0 AND greatest(quantity,0)),
    state text NOT NULL,
    reason text,
    FOREIGN KEY(warehouse,bin) REFERENCES shelf
);
CREATE UNIQUE INDEX received_unit ON logistics_doc(sku,serial) WHERE kind='RECEIPT' AND serial<>'';
CREATE UNIQUE INDEX one_shipment ON logistics_doc(source) WHERE kind='SHIPMENT';

CREATE TABLE inventory_balance (
    warehouse varchar(32),
    bin varchar(32),
    sku varchar(32) REFERENCES product(sku),
    serial text,
    waiting bigint NOT NULL DEFAULT 0 CHECK(waiting>=0),
    isolated bigint NOT NULL DEFAULT 0 CHECK(isolated>=0),
    available bigint NOT NULL DEFAULT 0 CHECK(available>=0),
    reserved bigint NOT NULL DEFAULT 0 CHECK(reserved>=0),
    PRIMARY KEY (warehouse,bin,sku,serial),
    FOREIGN KEY(warehouse,bin) REFERENCES shelf,
    CHECK(serial='' OR waiting+isolated+available+reserved<=1)
);
CREATE UNIQUE INDEX unit_location ON inventory_balance(sku,serial)
    WHERE serial<>'' AND waiting+isolated+available+reserved>0;

CREATE TABLE logistics_event (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor text NOT NULL,
    action text NOT NULL,
    request_key uuid NOT NULL,
    payload jsonb NOT NULL,
    number text NOT NULL REFERENCES logistics_doc(number),
    source text,
    previous_state text,
    current_state text NOT NULL,
    business_date date NOT NULL,
    occurred_at timestamptz NOT NULL,
    warehouse varchar(32) NOT NULL,
    bin varchar(32) NOT NULL,
    sku varchar(32) NOT NULL,
    serial text NOT NULL,
    waiting bigint NOT NULL,
    isolated bigint NOT NULL,
    available bigint NOT NULL,
    reserved bigint NOT NULL,
    UNIQUE(actor,action,request_key)
);
CREATE INDEX logistics_timeline ON logistics_event(number,id);
