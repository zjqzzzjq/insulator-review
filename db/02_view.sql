SET DEFINE OFF
SET SQLBLANKLINES ON
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CURRENT_SCHEMA = INSULATOR_APP;

CREATE OR REPLACE VIEW v_current_run AS
SELECT run_id, image_id, run_no, model_id, result_source
FROM (
    SELECT r.run_id, r.image_id, r.run_no, r.model_id, r.result_source,
           ROW_NUMBER() OVER (PARTITION BY r.image_id ORDER BY r.run_no DESC, r.run_id DESC) AS rn
      FROM detection_run r
     WHERE r.run_state = 'SUCCESS'
)
WHERE rn = 1;

CREATE OR REPLACE VIEW v_review_queue AS
SELECT c.run_id, i.image_id, i.task_id, t.line_id, i.captured_at, i.weather_code,
       i.quality_flag, NVL(b.candidate_cnt, 0) AS candidate_cnt
  FROM v_current_run c
  JOIN inspection_image i ON i.image_id = c.image_id
  JOIN inspection_task t ON t.task_id = i.task_id
  LEFT JOIN image_review v ON v.run_id = c.run_id
  LEFT JOIN (SELECT run_id, COUNT(*) AS candidate_cnt FROM detection_box GROUP BY run_id) b
    ON b.run_id = c.run_id
 WHERE v.review_id IS NULL
   AND t.task_state IN ('DETECTING', 'REVIEWING');

CREATE OR REPLACE VIEW v_image_filter AS
SELECT i.image_id, i.task_id, t.line_id, l.line_name, i.captured_at, i.weather_code,
       i.quality_flag, i.file_key, i.thumb_key, NVL(v.verdict, 'PENDING') AS review_status,
       v.verdict, v.reviewer_id, v.submitted_at
  FROM inspection_image i
  JOIN inspection_task t ON t.task_id = i.task_id
  JOIN power_line l ON l.line_id = t.line_id
  LEFT JOIN v_current_run c ON c.image_id = i.image_id
  LEFT JOIN image_review v ON v.run_id = c.run_id;

CREATE OR REPLACE VIEW v_review_result AS
SELECT i.image_id, i.task_id, t.line_id, l.line_name, i.captured_at, i.weather_code,
       i.quality_flag, c.run_id, v.review_id, v.reviewer_id,
       NVL(v.verdict, 'PENDING') AS review_status, v.verdict, v.note_text, v.submitted_at,
       NVL(x.keep_cnt, 0) AS keep_cnt, NVL(x.reject_cnt, 0) AS reject_cnt,
       NVL(x.adjust_cnt, 0) AS adjust_cnt, NVL(x.add_cnt, 0) AS add_cnt
  FROM inspection_image i
  JOIN inspection_task t ON t.task_id = i.task_id
  JOIN power_line l ON l.line_id = t.line_id
  LEFT JOIN v_current_run c ON c.image_id = i.image_id
  LEFT JOIN image_review v ON v.run_id = c.run_id
  LEFT JOIN (
      SELECT review_id,
             SUM(CASE WHEN decision='KEEP' THEN 1 ELSE 0 END) AS keep_cnt,
             SUM(CASE WHEN decision='REJECT' THEN 1 ELSE 0 END) AS reject_cnt,
             SUM(CASE WHEN decision='ADJUST' THEN 1 ELSE 0 END) AS adjust_cnt,
             SUM(CASE WHEN decision='ADD' THEN 1 ELSE 0 END) AS add_cnt
        FROM review_item GROUP BY review_id
  ) x ON x.review_id = v.review_id;

CREATE OR REPLACE VIEW v_task_progress AS
SELECT t.task_id, t.task_code, t.line_id, l.line_name, t.planned_date, t.task_state,
       COUNT(DISTINCT i.image_id) AS image_cnt,
       COUNT(DISTINCT c.run_id) AS detected_cnt,
       COUNT(DISTINCT v.review_id) AS reviewed_cnt,
       COUNT(DISTINCT CASE WHEN c.run_id IS NOT NULL AND v.review_id IS NULL THEN i.image_id END) AS pending_cnt,
       CASE WHEN COUNT(DISTINCT i.image_id)=0 THEN 0
            ELSE ROUND(COUNT(DISTINCT v.review_id)/COUNT(DISTINCT i.image_id),4) END AS completion_rate
  FROM inspection_task t
  JOIN power_line l ON l.line_id=t.line_id
  LEFT JOIN inspection_image i ON i.task_id=t.task_id
  LEFT JOIN v_current_run c ON c.image_id=i.image_id
  LEFT JOIN image_review v ON v.run_id=c.run_id
 GROUP BY t.task_id,t.task_code,t.line_id,l.line_name,t.planned_date,t.task_state;

PROMPT Checking all five required Oracle views
SELECT object_name, status FROM user_objects
 WHERE object_type='VIEW' AND object_name IN ('V_CURRENT_RUN','V_REVIEW_QUEUE','V_IMAGE_FILTER','V_REVIEW_RESULT','V_TASK_PROGRESS')
 ORDER BY object_name;
SELECT COUNT(*) AS pending_review_images FROM v_review_result WHERE review_status='PENDING';
