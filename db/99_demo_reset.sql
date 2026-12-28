SET DEFINE OFF
SET SERVEROUTPUT ON
SET SQLBLANKLINES ON
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CURRENT_SCHEMA = INSULATOR_APP;

PROMPT Resetting the explicitly selected demo schema. This deletes demo operational records.
DELETE FROM review_item;
DELETE FROM image_review;
DELETE FROM detection_box;
DELETE FROM detection_run;
DELETE FROM inspection_image;
DELETE FROM inspection_task;
DELETE FROM power_line;
DELETE FROM audit_event;
DELETE FROM app_user;
-- Model versions and the real ONNX inventory intentionally remain registered.
COMMIT;
PROMPT Rebuilding the base demonstration records
@@04_seed_base.sql
COMMIT;
PROMPT Generating formal review rows through P_SUBMIT_REVIEW
@@05_seed_review.sql
COMMIT;
PROMPT Demo reset completed. Verify the table counts and queue before opening the application.
