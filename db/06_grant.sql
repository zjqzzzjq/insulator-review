-- Run as a local Oracle administrator for a separate, manually controlled demo schema.
-- The application itself continues to use INSULATOR_APP, as required by the coursework contract.
SET DEFINE OFF
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
CREATE ROLE rl_inspector;
CREATE ROLE rl_reviewer;
CREATE ROLE rl_admin;
GRANT SELECT ON insulator_app.v_task_progress TO rl_inspector, rl_reviewer, rl_admin;
GRANT SELECT ON insulator_app.v_review_queue TO rl_reviewer, rl_admin;
GRANT SELECT ON insulator_app.v_review_result TO rl_reviewer, rl_admin;
GRANT SELECT ON insulator_app.v_image_filter TO rl_inspector, rl_reviewer, rl_admin;
GRANT EXECUTE ON insulator_app.p_submit_review TO rl_reviewer, rl_admin;
GRANT EXECUTE ON insulator_app.f_is_archivable TO rl_inspector, rl_admin;
-- Re-run GRANTs individually if a role already exists. The schema remains single-account for this demo.
