CREATE TABLE partner (
    id varchar(32) PRIMARY KEY,
    name text NOT NULL CHECK (btrim(name) <> '')
);
CREATE TABLE partner_role (
    partner_id varchar(32) REFERENCES partner(id),
    role text CHECK (role IN ('SUPPLIER','CUSTOMER')),
    valid_from date NOT NULL,
    valid_to date NOT NULL CHECK (valid_to >= valid_from),
    stopped boolean NOT NULL,
    PRIMARY KEY (partner_id,role)
);
INSERT INTO partner VALUES ('HAZUKI','葉月機材'),('HOKA','帆丘設計');
INSERT INTO partner_role VALUES
 ('HAZUKI','SUPPLIER','2000-01-01','9999-12-31',false),
 ('HOKA','CUSTOMER','2000-01-01','9999-12-31',false);
