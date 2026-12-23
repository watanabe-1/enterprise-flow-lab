-- V1 data must meet the stricter rule. Do not rewrite historical identifiers.
ALTER TABLE product
    ADD CONSTRAINT product_sku_segments CHECK (sku ~ '^[A-Z0-9]+(-[A-Z0-9]+)*$'),
    ADD COLUMN version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    ADD COLUMN retired boolean NOT NULL DEFAULT false;
