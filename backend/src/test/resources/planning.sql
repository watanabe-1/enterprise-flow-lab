-- Dedicated verification only. At Apr 28 close: 56 shipped, 12 free, 8 still on order.
INSERT INTO product(sku,name,serialized) VALUES ('PLAN-LAB','補充演習用部品',false);
INSERT INTO accounting_mode VALUES ('PLAN-LAB',false);
INSERT INTO logistics_doc(number,kind,source,partner_id,actor,warehouse,bin,sku,quantity,state)
VALUES ('PLAN-PO','ORDER',NULL,'HAZUKI','purchasing','E01','A-01','PLAN-LAB',76,'PARTIAL'),
 ('PLAN-GR','RECEIPT','PLAN-PO','HAZUKI','warehouse','E01','A-01','PLAN-LAB',68,'STORED'),
 ('PLAN-SO','SALE',NULL,'HOKA','sales','E01','A-01','PLAN-LAB',56,'SHIPPED'),
 ('PLAN-GI','SHIPMENT','PLAN-SO','HOKA','warehouse','E01','A-01','PLAN-LAB',56,'SHIPPED');
UPDATE logistics_doc SET processed=68 WHERE number='PLAN-PO';
INSERT INTO inventory_balance(warehouse,bin,sku,serial,available) VALUES ('E01','A-01','PLAN-LAB','',12);
INSERT INTO logistics_event(actor,action,request_key,payload,number,source,current_state,business_date,occurred_at,
 warehouse,bin,sku,serial,waiting,isolated,available,reserved)
SELECT actor,action,gen_random_uuid(),'{}',doc,ref,state,(ts AT TIME ZONE 'Asia/Tokyo')::date,ts,
'E01','A-01','PLAN-LAB','',waiting,0,available,reserved
FROM (VALUES
 ('purchasing','ORDER','PLAN-PO',NULL,'OPEN','2024-03-25 08:00+09'::timestamptz,0,0,0),
 ('warehouse','RECEIVE','PLAN-GR','PLAN-PO','WAITING','2024-04-01 08:00+09',68,0,0),
 ('warehouse','ACCEPT','PLAN-GR','PLAN-GR','CHECKED','2024-04-01 09:00+09',0,0,0),
 ('warehouse','STORE','PLAN-GR','PLAN-GR','STORED','2024-04-01 10:00+09',-68,68,0),
 ('sales','SALE','PLAN-SO',NULL,'NEW','2024-04-14 10:00+09',0,0,0),
 ('sales','RESERVE','PLAN-SO','PLAN-SO','RESERVED','2024-04-14 11:00+09',0,-56,56),
 ('warehouse','SHIP','PLAN-GI','PLAN-SO','SHIPPED','2024-04-15 10:00+09',0,0,-56)
) x(actor,action,doc,ref,state,ts,waiting,available,reserved);
