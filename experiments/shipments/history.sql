-- Only in a dedicated phase5_run database. Retain raw deliveries across process restarts.
CREATE TABLE arrivals (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 stage text NOT NULL,
 source text NOT NULL CHECK(source IN ('FILE','KAFKA')),
 position bigint NOT NULL,
 received_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 message text NOT NULL,
 shipment text NOT NULL,
 decision text NOT NULL CHECK(decision IN ('APPLIED','DUPLICATE','CONFLICT','UNKNOWN'))
);
CREATE UNIQUE INDEX accepted_once ON arrivals(source,shipment) WHERE decision='APPLIED';
CREATE VIEW quarantine AS SELECT * FROM arrivals WHERE decision IN ('CONFLICT','UNKNOWN');
CREATE TABLE comparison_result(
 stage text PRIMARY KEY,
 checked_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 expected text[] NOT NULL,
 observed text[] NOT NULL,
 missing text[] NOT NULL
);
CREATE VIEW shipment_source AS
 SELECT e.id AS event_id,e.number AS shipment,e.business_date,e.occurred_at,e.warehouse,e.sku,d.quantity
 FROM logistics_event e JOIN logistics_doc d ON d.number=e.number
 WHERE e.action='SHIP' AND d.kind='SHIPMENT';
