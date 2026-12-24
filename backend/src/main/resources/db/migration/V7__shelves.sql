CREATE TABLE warehouse (
    code varchar(32) PRIMARY KEY,
    name text NOT NULL
);
CREATE TABLE shelf (
    warehouse varchar(32) REFERENCES warehouse(code),
    bin varchar(32),
    PRIMARY KEY(warehouse,bin)
);
INSERT INTO warehouse VALUES ('E01','東湾DC'),('W01','西丘DC');
INSERT INTO shelf VALUES ('E01','A-01'),('W01','B-01');
