-- One row per difference. Unfinished months include missing dates.
WITH totals AS (
 SELECT period_end,day,sum(entries) AS entries,sum(debit) AS turnover
 FROM close_expected GROUP BY period_end,day
)
SELECT e.period_end,e.day,e.account AS difference
 FROM close_expected e LEFT JOIN close_line l USING(period_end,day,account)
 WHERE (e.debit,e.credit) IS DISTINCT FROM (l.debit,l.credit)
UNION ALL
SELECT t.period_end,t.day,'DAILY' FROM totals t LEFT JOIN close_day d USING(period_end,day)
 WHERE (t.entries,t.turnover) IS DISTINCT FROM (d.entries,d.turnover)
UNION ALL
SELECT t.period_end,NULL,'BALANCE '||t.code FROM close_trial t
 LEFT JOIN journal j ON j.business_date<=t.period_end AND t.code IN(j.debit,j.credit)
 GROUP BY t.period_end,t.code,t.balance
 HAVING t.balance<>coalesce(sum(CASE WHEN t.code=j.debit THEN j.amount ELSE -j.amount END),0)
ORDER BY 1,2,3;
