-- How regularly do people use the app (B-103)? One line for each UTC month of the last 90 days. Since version 2.1.0, the
-- session that counts a day with use in a month sends a mark at the 1st (user_month), the 2nd, the 4th and the 8th day.
-- A group is the number of one mark minus the number of the next one:
-- - randoms: 1 day; occasionals: 2 or 3 days; regulars: 4 to 7 days; ultras: 8 days or more.
-- The month that goes on is not complete. The 90-day deletion removes the first days of the oldest month.
-- Run (in analytics-worker): npm run query -- queries/regularity.sql
WITH marks AS (
  SELECT strftime('%Y-%m', first_received_at / 1000, 'unixepoch') AS month,
         SUM(json_extract(counters, '$.user_month') IS NOT NULL) AS d1,
         SUM(json_extract(counters, '$.user_month_d2') IS NOT NULL) AS d2,
         SUM(json_extract(counters, '$.user_month_d4') IS NOT NULL) AS d4,
         SUM(json_extract(counters, '$.user_month_d8') IS NOT NULL) AS d8
  FROM analytics_session
  WHERE app_version <> 'synthetic-smoke'
  GROUP BY month
)
SELECT month,
       d1 AS users,
       MAX(d1 - d2, 0) AS randoms,
       MAX(d2 - d4, 0) AS occasionals,
       MAX(d4 - d8, 0) AS regulars,
       d8 AS ultras
FROM marks
ORDER BY month DESC;
