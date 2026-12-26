CREATE TABLE shipment_outbox (
 event_id bigint PRIMARY KEY REFERENCES logistics_event(id) ON DELETE CASCADE,
 shipment text NOT NULL UNIQUE,
 business_date date NOT NULL,
 occurred_at timestamptz NOT NULL,
 warehouse text NOT NULL,
 sku text NOT NULL,
 quantity bigint NOT NULL CHECK (quantity>0),
 published_at timestamptz
);
CREATE INDEX pending_shipments ON shipment_outbox(event_id) WHERE published_at IS NULL;

CREATE FUNCTION enqueue_shipment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO shipment_outbox(event_id,shipment,business_date,occurred_at,warehouse,sku,quantity)
 VALUES (NEW.id,NEW.number,NEW.business_date,NEW.occurred_at,NEW.warehouse,NEW.sku,-NEW.reserved);
 RETURN NEW;
END
$$;
CREATE TRIGGER enqueue_shipment AFTER INSERT ON logistics_event
 FOR EACH ROW WHEN (NEW.action='SHIP') EXECUTE FUNCTION enqueue_shipment();
