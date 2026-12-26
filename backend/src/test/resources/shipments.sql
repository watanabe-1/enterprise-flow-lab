-- Dedicated stream exercise only. Quantity-only sales across midnight in Tokyo.
INSERT INTO product(sku,name,serialized) VALUES('STREAM-LAB','速報確認用部品',false);
INSERT INTO accounting_mode VALUES ('STREAM-LAB',false);
INSERT INTO logistics_doc(number,kind,partner_id,actor,warehouse,bin,sku,quantity,state)
SELECT 'SO-STREAM-'||n,'SALE','HOKA','sales','E01','A-01','STREAM-LAB',n,'SHIPPED'
FROM generate_series(2,4) n;
INSERT INTO logistics_doc(number,kind,source,partner_id,actor,warehouse,bin,sku,quantity,state)
SELECT 'GI-STREAM-'||n,'SHIPMENT','SO-STREAM-'||n,'HOKA','warehouse','E01','A-01','STREAM-LAB',n,'SHIPPED'
FROM generate_series(2,4) n;
-- Available 9, allocate 2+3+4 before shipping. One later return remains isolated.
INSERT INTO inventory_balance(warehouse,bin,sku,serial,isolated) VALUES ('E01','A-01','STREAM-LAB','',1);
INSERT INTO logistics_doc(number,kind,actor,warehouse,bin,sku,quantity,state,reason)
VALUES ('AD-STREAM','ADJUSTMENT','warehouse','E01','A-01','STREAM-LAB',9,'ADJUSTED','opening');
INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
warehouse,bin,sku,serial,waiting,isolated,available,reserved)
VALUES ('admin','AUTHORIZE',gen_random_uuid(),'{}','AD-STREAM','ADJUSTED','2024-02-28','2024-02-28 09:00+09',
'E01','A-01','STREAM-LAB','',0,0,9,0);
INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
warehouse,bin,sku,serial,waiting,isolated,available,reserved)
SELECT 'sales','RESERVE',gen_random_uuid(),'{}','SO-STREAM-'||n,'RESERVED','2024-02-28','2024-02-28 10:00+09',
'E01','A-01','STREAM-LAB','',0,0,-n,n FROM generate_series(2,4) n;
INSERT INTO logistics_event(actor,action,request_key,payload,number,source,current_state,business_date,occurred_at,
warehouse,bin,sku,serial,waiting,isolated,available,reserved)
SELECT 'warehouse','SHIP',gen_random_uuid(),'{}','GI-STREAM-'||n,'SO-STREAM-'||n,'SHIPPED',
(ts AT TIME ZONE 'Asia/Tokyo')::date,ts,'E01','A-01','STREAM-LAB','',0,0,0,-n
FROM (VALUES (2,'2024-02-28 14:58Z'::timestamptz),(3,'2024-02-28 14:59Z'),(4,'2024-02-28 15:00Z')) x(n,ts);
UPDATE logistics_doc SET state='PART_RETURNED',processed=1 WHERE number='GI-STREAM-3';
INSERT INTO logistics_doc(number,kind,source,partner_id,actor,warehouse,bin,sku,quantity,state)
VALUES ('RT-STREAM','RETURN','GI-STREAM-3','HOKA','warehouse','E01','A-01','STREAM-LAB',1,'QUARANTINED');
INSERT INTO logistics_event(actor,action,request_key,payload,number,source,current_state,business_date,occurred_at,
warehouse,bin,sku,serial,waiting,isolated,available,reserved)
VALUES ('warehouse','RETURN',gen_random_uuid(),'{}','RT-STREAM','GI-STREAM-3','QUARANTINED',
'2024-02-29','2024-02-29 10:00+09','E01','A-01','STREAM-LAB','',0,1,0,0);
