-- February 2024, isolated verification DB only. One product and seven pairs.
INSERT INTO product(sku,name,serialized) VALUES('CLOSE-LAB','月次照合用ケーブル',false);
INSERT INTO accounting_mode VALUES ('CLOSE-LAB',true);
INSERT INTO logistics_doc(number,kind,source,partner_id,actor,warehouse,bin,sku,quantity,state)
VALUES ('PO-LAB','ORDER',NULL,'HAZUKI','purchasing','E01','A-01','CLOSE-LAB',10,'RECEIVED'),
 ('GR-LAB1','RECEIPT','PO-LAB','HAZUKI','warehouse','E01','A-01','CLOSE-LAB',6,'STORED'),
 ('GR-LAB2','RECEIPT','PO-LAB','HAZUKI','warehouse','E01','A-01','CLOSE-LAB',4,'STORED'),
 ('SO-LAB','SALE',NULL,'HOKA','sales','E01','A-01','CLOSE-LAB',6,'SHIPPED'),
 ('GI-LAB','SHIPMENT','SO-LAB','HOKA','warehouse','E01','A-01','CLOSE-LAB',6,'SHIPPED');
UPDATE logistics_doc SET processed=10 WHERE number='PO-LAB';
INSERT INTO trade_price VALUES('PO-LAB',1000),('SO-LAB',1500);
INSERT INTO inventory_balance(warehouse,bin,sku,serial,available) VALUES('E01','A-01','CLOSE-LAB','',4);
INSERT INTO logistics_event(actor,action,request_key,payload,number,source,current_state,business_date,occurred_at,
 warehouse,bin,sku,serial,waiting,isolated,available,reserved)
SELECT actor,action,gen_random_uuid(),'{}',doc,ref,state,day::date,(day::date + time '09:00') AT TIME ZONE 'Asia/Tokyo',
 'E01','A-01','CLOSE-LAB','',waiting,0,available,reserved
FROM (VALUES
 ('warehouse','RECEIVE','GR-LAB1','PO-LAB','WAITING','2024-02-01',6,0,0),
 ('warehouse','ACCEPT','GR-LAB1','GR-LAB1','CHECKED','2024-02-01',0,0,0),
 ('warehouse','STORE','GR-LAB1','GR-LAB1','STORED','2024-02-01',-6,6,0),
 ('warehouse','RECEIVE','GR-LAB2','PO-LAB','WAITING','2024-02-05',4,0,0),
 ('warehouse','ACCEPT','GR-LAB2','GR-LAB2','CHECKED','2024-02-05',0,0,0),
 ('warehouse','STORE','GR-LAB2','GR-LAB2','STORED','2024-02-05',-4,4,0),
 ('sales','RESERVE','SO-LAB','SO-LAB','RESERVED','2024-02-10',0,-6,6),
 ('warehouse','SHIP','GI-LAB','SO-LAB','SHIPPED','2024-02-12',0,0,-6)
) x(actor,action,doc,ref,state,day,waiting,available,reserved);

INSERT INTO journal(event_id,kind,document,sku,serial,partner,business_date,actor,debit,credit,amount,units)
SELECT e.id,x.kind,e.number,e.sku,e.serial,d.partner_id,e.business_date,e.actor,x.debit,x.credit,x.amount,x.units
FROM logistics_event e JOIN logistics_doc d USING(number)
JOIN (VALUES ('GR-LAB1','PURCHASE','GOODS','AP',6000,6),('GR-LAB2','PURCHASE','GOODS','AP',4000,4),
 ('GI-LAB','SALE','AR','SALES',9000,0),('GI-LAB','ISSUE','COST','GOODS',6000,-6))
 x(doc,kind,debit,credit,amount,units) ON e.number=x.doc WHERE e.action IN ('ACCEPT','SHIP');

INSERT INTO settlement(actor,request_key,action,document,amount,business_date)
VALUES ('accounting',gen_random_uuid(),'COLLECT','GI-LAB',9000,'2024-02-15'),
 ('accounting',gen_random_uuid(),'PAY','GR-LAB1',6000,'2024-02-20'),
 ('accounting',gen_random_uuid(),'PAY','GR-LAB2',1000,'2024-02-29');
INSERT INTO journal(settlement_id,kind,document,sku,serial,partner,business_date,actor,debit,credit,amount,units)
SELECT s.id,s.action,s.document,d.sku,d.serial,d.partner_id,s.business_date,s.actor,
 CASE WHEN s.action='COLLECT' THEN 'BANK' ELSE 'AP' END,CASE WHEN s.action='COLLECT' THEN 'AR' ELSE 'BANK' END,s.amount,0
FROM settlement s JOIN logistics_doc d ON s.document=d.number WHERE d.sku='CLOSE-LAB';
