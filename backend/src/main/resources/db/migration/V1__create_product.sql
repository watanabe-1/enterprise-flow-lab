CREATE TABLE product (
    sku varchar(32) PRIMARY KEY CHECK (sku ~ '^[A-Z0-9-]+$'),
    name varchar(100) NOT NULL CHECK (btrim(name) <> ''),
    serialized boolean NOT NULL
);

INSERT INTO product (sku, name, serialized) VALUES
    ('PH-001', 'スマートフォン', true),
    ('PC-001', 'ノートPC', true),
    ('SIM-001', '通信SIM', true),
    ('HA-001', '空気清浄機', false),
    ('AC-001', 'USBハブ', false);
