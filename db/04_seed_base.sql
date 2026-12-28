-- Idempotent first-run account seed. Run as INSULATOR_APP after 01_ddl.sql.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
MERGE INTO app_user target
USING (SELECT 'admin' username FROM dual) source
ON (target.username = source.username)
WHEN NOT MATCHED THEN INSERT (username,password_hash,display_name,role_code,status)
VALUES ('admin','PENDING_LOCAL_SETUP','System Administrator','ADMIN','LOCKED');
COMMIT;
MERGE INTO power_line target
USING (SELECT 'DEMO-LINE-001' line_code FROM dual) source
ON (target.line_code = source.line_code)
WHEN NOT MATCHED THEN INSERT (line_code,line_name,voltage_level,start_station,end_station,status)
VALUES ('DEMO-LINE-001','Demo transmission line','220kV','Start station','End station','ACTIVE');
INSERT INTO inspection_task(task_code,line_id,owner_id,task_type,planned_date,task_state)
SELECT 'DEMO-TASK-001', l.line_id, u.user_id, 'ROUTINE', TRUNC(SYSDATE), 'DRAFT'
  FROM power_line l CROSS JOIN app_user u
 WHERE l.line_code='DEMO-LINE-001' AND u.username='admin'
   AND NOT EXISTS (SELECT 1 FROM inspection_task t WHERE t.task_code='DEMO-TASK-001');
COMMIT;
SELECT user_id, username, display_name, role_code, status FROM app_user WHERE username='admin';
SELECT task_id,task_code,line_name,task_state FROM v_task_progress WHERE task_code='DEMO-TASK-001';
EXIT
