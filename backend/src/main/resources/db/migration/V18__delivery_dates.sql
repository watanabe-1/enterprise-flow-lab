CREATE TABLE delivery_date (
 document text NOT NULL REFERENCES logistics_doc(number),
 revision integer NOT NULL CHECK(revision>0),
 due date NOT NULL,
 reason text NOT NULL CHECK(length(trim(reason)) BETWEEN 1 AND 120),
 actor text NOT NULL,
 request_key uuid NOT NULL,
 recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 PRIMARY KEY(document,revision),
 UNIQUE(actor,request_key)
);
