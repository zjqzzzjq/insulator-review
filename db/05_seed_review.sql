SET DEFINE OFF
SET SERVEROUTPUT ON
SET SQLBLANKLINES ON
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
ALTER SESSION SET CURRENT_SCHEMA = INSULATOR_APP;

DECLARE
    v_reviewer_id app_user.user_id%TYPE;
    v_review_id image_review.review_id%TYPE;
    v_items CLOB;
    v_verdict VARCHAR2(20);
    v_done PLS_INTEGER := 0;
    v_box_count PLS_INTEGER;
    v_valid_count PLS_INTEGER;
BEGIN
    SELECT MIN(user_id) INTO v_reviewer_id
      FROM app_user WHERE role_code='REVIEWER' AND status='ACTIVE';
    IF v_reviewer_id IS NULL THEN
        RAISE_APPLICATION_ERROR(-20051,'缺少 ACTIVE REVIEWER。先运行 04_seed_base.sql。');
    END IF;
    FOR rec IN (
        SELECT run_id FROM v_review_queue ORDER BY image_id, run_id FETCH FIRST 40 ROWS ONLY
    ) LOOP
        SELECT NVL(JSON_ARRAYAGG(
                    JSON_OBJECT(
                        'boxId' VALUE box_id,
                        'decision' VALUE CASE WHEN MOD(box_id,5)=0 THEN 'REJECT' ELSE 'KEEP' END,
                        'x1' VALUE NULL, 'y1' VALUE NULL, 'x2' VALUE NULL, 'y2' VALUE NULL,
                        'reasonCode' VALUE CASE WHEN MOD(box_id,5)=0 THEN 'FP' ELSE NULL END
                        RETURNING CLOB
                    ) ORDER BY box_id RETURNING CLOB
                ), TO_CLOB('[]'))
          INTO v_items FROM detection_box WHERE run_id=rec.run_id;
        SELECT COUNT(*),COUNT(CASE WHEN MOD(box_id,5)<>0 THEN 1 END)
          INTO v_box_count,v_valid_count FROM detection_box WHERE run_id=rec.run_id;
        v_verdict := CASE WHEN v_valid_count>0 THEN 'PRESENT' ELSE 'ABSENT' END;
        IF v_box_count=0 THEN v_items := TO_CLOB('[]'); END IF;
        BEGIN
            p_submit_review(rec.run_id,v_reviewer_id,v_verdict,v_items,'可重复执行的 SQL*Plus 演示复核',v_review_id);
            v_done := v_done + 1;
        EXCEPTION WHEN OTHERS THEN
            DBMS_OUTPUT.PUT_LINE('复核失败，run_id='||rec.run_id||'，'||SQLERRM);
            RAISE;
        END;
    END LOOP;
    DBMS_OUTPUT.PUT_LINE('本次新增复核数='||v_done);
    IF v_done=0 THEN
        RAISE_APPLICATION_ERROR(-20052,'当前 v_review_queue 为空。需要甲方检测成功轮次和至少一张符合队列状态的任务图片。');
    END IF;
END;
/

PROMPT Review and trigger audit counts
SELECT COUNT(*) AS image_review_count FROM image_review;
SELECT COUNT(*) AS review_submit_audit_count FROM audit_event WHERE event_type='REVIEW_SUBMIT';
