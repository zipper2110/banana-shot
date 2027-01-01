-- Question 2, details: failure reasons, export options, and output resolutions in the last 30 days.
-- export_fail_ counts failed exports, and export_err_ the kind of the error of these exports. export_opt_ and export_res_ count started exports.
-- Run (in analytics-worker): npm run query -- queries/export-details.sql
WITH recent AS (
  SELECT counters FROM analytics_session
  WHERE app_version <> 'synthetic-smoke' AND level = 'extended'
    AND last_received_at >= (CAST(strftime('%s', 'now') AS INTEGER) - 30 * 86400) * 1000
)
SELECT c.key AS counter, COUNT(*) AS sessions, SUM(c.value) AS total
FROM recent, json_each(recent.counters) AS c
WHERE c.key LIKE 'export\_fail\_%' ESCAPE '\'
   OR c.key LIKE 'export\_err\_%' ESCAPE '\'
   OR c.key LIKE 'export\_opt\_%' ESCAPE '\'
   OR c.key LIKE 'export\_res\_%' ESCAPE '\'
GROUP BY c.key
ORDER BY c.key;
