-- Run as the object owner after schema installation, then again after B's seeds.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET DEFINE OFF
SET PAGESIZE 120
SET LINESIZE 160

SELECT object_type, COUNT(*) AS object_count FROM user_objects
WHERE object_type IN ('TABLE','VIEW','INDEX','SEQUENCE','PROCEDURE','FUNCTION','TRIGGER')
GROUP BY object_type ORDER BY object_type;
SELECT name, type, line, text FROM user_errors WHERE attribute='ERROR' ORDER BY name, sequence;

SELECT totals.*, CASE WHEN rows_in_table>=20 THEN 'PASS' ELSE 'PENDING' END AS seed_check
FROM (
    SELECT 'APP_USER' table_name, COUNT(*) rows_in_table FROM app_user UNION ALL
    SELECT 'POWER_LINE', COUNT(*) FROM power_line UNION ALL
    SELECT 'INSPECTION_TASK', COUNT(*) FROM inspection_task UNION ALL
    SELECT 'INSPECTION_IMAGE', COUNT(*) FROM inspection_image UNION ALL
    SELECT 'MODEL_VERSION', COUNT(*) FROM model_version UNION ALL
    SELECT 'DETECTION_RUN', COUNT(*) FROM detection_run UNION ALL
    SELECT 'DETECTION_BOX', COUNT(*) FROM detection_box UNION ALL
    SELECT 'IMAGE_REVIEW', COUNT(*) FROM image_review UNION ALL
    SELECT 'REVIEW_ITEM', COUNT(*) FROM review_item UNION ALL
    SELECT 'AUDIT_EVENT', COUNT(*) FROM audit_event
) totals ORDER BY table_name;

SELECT COUNT(DISTINCT weight_sha256) AS registered_hashes,
       COUNT(CASE WHEN is_active='Y' THEN 1 END) AS active_models
FROM model_version;

SAVEPOINT before_course_plan;
DELETE FROM plan_table WHERE statement_id='INSULATOR_FILTER';
EXPLAIN PLAN SET STATEMENT_ID='INSULATOR_FILTER' FOR
SELECT line_name,image_id,captured_at,weather_code,verdict
FROM v_image_filter
WHERE line_id=1
  AND captured_at>=TIMESTAMP '2026-01-01 00:00:00'
  AND captured_at<TIMESTAMP '2027-01-01 00:00:00'
  AND review_status='PENDING' AND weather_code='CLEAR'
ORDER BY captured_at DESC;
SELECT * FROM TABLE(dbms_xplan.display(NULL,'INSULATOR_FILTER','TYPICAL'));
ROLLBACK TO before_course_plan;
