ALTER TABLE stock_count
 ADD COLUMN original text UNIQUE REFERENCES logistics_doc(number),
 ADD COLUMN damaged bigint CHECK (damaged > 0 AND damaged <= baseline);
