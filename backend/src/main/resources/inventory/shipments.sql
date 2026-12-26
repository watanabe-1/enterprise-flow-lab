SELECT warehouse,sku,sum(-reserved) AS units FROM logistics_event
WHERE action='SHIP' AND business_date BETWEEN ? AND ?
AND occurred_at < ((?::date+1)::timestamp AT TIME ZONE 'Asia/Tokyo')
GROUP BY warehouse,sku
