-- Run after 01, 02 and 03. The fixtures are rolled back, including on failure.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET SERVEROUTPUT ON
SET DEFINE OFF

DECLARE
    v_tag VARCHAR2(32) := rawtohex(sys_guid());
    v_user NUMBER; v_inspector NUMBER; v_admin NUMBER; v_line NUMBER; v_task NUMBER; v_model NUMBER;
    v_img NUMBER; v_img2 NUMBER; v_run NUMBER; v_bad NUMBER; v_next NUMBER; v_box NUMBER;
    v_review NUMBER; v_count NUMBER; v_items CLOB;
    PROCEDURE expect(p_ok BOOLEAN,p_label VARCHAR2) IS
    BEGIN
        IF p_ok IS NULL OR NOT p_ok THEN raise_application_error(-20990,p_label); END IF;
    END;
    PROCEDURE reject_review(p_expected NUMBER,p_run NUMBER,p_actor NUMBER,p_verdict VARCHAR2,
                            p_items CLOB,p_note VARCHAR2 DEFAULT NULL) IS
        v_result NUMBER;
    BEGIN
        p_submit_review(p_run,p_actor,p_verdict,p_items,p_note,v_result);
        raise_application_error(-20991,'Expected rejection '||p_expected);
    EXCEPTION WHEN OTHERS THEN
        IF SQLCODE<>p_expected THEN RAISE; END IF;
    END;
BEGIN
    SAVEPOINT before_test;
    INSERT INTO app_user(username,password_hash,display_name,role_code)
    VALUES(v_tag,'fixture','reviewer','REVIEWER') RETURNING user_id INTO v_user;
    INSERT INTO app_user(username,password_hash,display_name,role_code)
    VALUES(v_tag||'I','fixture','inspector','INSPECTOR') RETURNING user_id INTO v_inspector;
    INSERT INTO app_user(username,password_hash,display_name,role_code)
    VALUES(v_tag||'A','fixture','administrator','ADMIN') RETURNING user_id INTO v_admin;
    INSERT INTO power_line(line_code,line_name,voltage_level) VALUES(v_tag,'fixture','110kV') RETURNING line_id INTO v_line;
    INSERT INTO inspection_task(task_code,line_id,owner_id,planned_date,task_state)
    VALUES(v_tag,v_line,v_user,sysdate,'REVIEWING') RETURNING task_id INTO v_task;
    expect(f_is_archivable(v_task) LIKE 'N:%','empty task');
    INSERT INTO model_version(model_code,model_version,input_size,weight_sha256,is_active,map50)
    VALUES(v_tag,'fixture',1280,rpad('0',64,'0'),'N',0.00002) RETURNING model_id INTO v_model;
    SELECT COUNT(*) INTO v_count FROM model_version WHERE model_id=v_model AND map50=0.00002;
    expect(v_count=1,'small nonzero model mAP50 preserved');
    BEGIN
        UPDATE model_version SET map50=1.00001 WHERE model_id=v_model;
        raise_application_error(-20997,'Invalid model mAP50 accepted');
    EXCEPTION WHEN OTHERS THEN IF SQLCODE<>-2290 THEN RAISE; END IF; END;
    INSERT INTO inspection_image(task_id,file_key,sha256,pixel_width,pixel_height,file_size,captured_at)
    VALUES(v_task,v_tag||'1',rpad('1',64,'1'),640,480,10,localtimestamp) RETURNING image_id INTO v_img;
    INSERT INTO inspection_image(task_id,file_key,sha256,pixel_width,pixel_height,file_size,captured_at)
    VALUES(v_task,v_tag||'2',rpad('2',64,'2'),640,480,10,localtimestamp) RETURNING image_id INTO v_img2;
    INSERT INTO detection_run(image_id,run_no,model_id,run_state,started_at)
    VALUES(v_img,1,v_model,'RUNNING',localtimestamp-interval '7' second) RETURNING run_id INTO v_run;
    INSERT INTO detection_run(image_id,run_no,model_id,run_state)
    VALUES(v_img2,1,v_model,'FAILED') RETURNING run_id INTO v_bad;
    reject_review(-20002,v_bad,v_user,'PRESENT','[]');
    BEGIN
        p_finish_run(v_run,'[{"classCode":"STRING","score":"0.75","x1":0,"y1":1,"x2":10,"y2":9}]');
        raise_application_error(-20994,'String-valued score accepted');
    EXCEPTION WHEN OTHERS THEN IF SQLCODE<>-20007 THEN RAISE; END IF; END;
    p_finish_run(v_run,'[]');
    SELECT count(*) INTO v_count FROM detection_run WHERE run_id=v_run AND elapsed_ms>=6900
        AND abs(elapsed_ms-(CAST(finished_at AS DATE)-CAST(started_at AS DATE))*86400000)<2000;
    expect(v_count=1,'elapsed time in milliseconds');
    BEGIN
        p_finish_run(v_run,'[]');
        raise_application_error(-20992,'Second finish accepted');
    EXCEPTION WHEN OTHERS THEN IF SQLCODE<>-20010 THEN RAISE; END IF; END;
    reject_review(-20001,v_run,v_inspector,'ABSENT','[]');
    reject_review(-20008,v_run,v_user,'PRESENT','[]');
    reject_review(-20005,v_run,v_user,'PRESENT','[{}]');
    reject_review(-20007,v_run,v_user,'PRESENT','[{"decision":"ADD","x1":"0","y1":0,"x2":5,"y2":6}]');
    reject_review(-20007,v_run,v_user,'PRESENT','[{"decision":"ADD","x1":0,"y1":0,"x2":641,"y2":6}]');
    v_items:='[{"decision":"ADD","x1":1,"y1":1,"x2":20,"y2":30},{"decision":"ADD","x1":25,"y1":10,"x2":40,"y2":40}]';
    SAVEPOINT before_review;
    UPDATE app_user SET status='DISABLED' WHERE user_id=v_admin;
    reject_review(-20001,v_run,v_admin,'PRESENT',v_items);
    UPDATE app_user SET status='ACTIVE' WHERE user_id=v_admin;
    p_submit_review(v_run,v_admin,'PRESENT',v_items,NULL,v_review);
    SELECT count(*) INTO v_count FROM image_review WHERE review_id=v_review AND reviewer_id=v_admin;
    expect(v_count=1,'administrator formal review');
    SELECT count(*) INTO v_count FROM review_item WHERE review_id=v_review;
    expect(v_count=2,'administrator added boxes');
    SELECT count(*) INTO v_count FROM audit_event WHERE target_id=v_review AND actor_id=v_admin AND target_type='IMAGE_REVIEW';
    expect(v_count=1,'administrator audit actor');
    reject_review(-20004,v_run,v_admin,'PRESENT',v_items);
    ROLLBACK TO before_review;
    p_submit_review(v_run,v_user,'PRESENT',v_items,NULL,v_review);
    SELECT count(*) INTO v_count FROM review_item WHERE review_id=v_review;
    expect(v_count=2,'two added boxes');
    SELECT count(*) INTO v_count FROM audit_event WHERE target_id=v_review AND target_type='IMAGE_REVIEW';
    expect(v_count=1,'review audit');
    ROLLBACK TO before_review;
    SELECT count(*) INTO v_count FROM audit_event WHERE target_id=v_review AND target_type='IMAGE_REVIEW';
    expect(v_count=0,'audit rollback');
    p_submit_review(v_run,v_user,'PRESENT',v_items,NULL,v_review);
    reject_review(-20004,v_run,v_user,'PRESENT',v_items);
    expect(f_is_archivable(v_task) LIKE 'N:%','failed image cannot archive');

    INSERT INTO detection_run(image_id,run_no,model_id,run_state,started_at)
    VALUES(v_img2,2,v_model,'RUNNING',localtimestamp) RETURNING run_id INTO v_next;
    p_finish_run(v_next,'[{"classCode":"STRING","score":0.75,"x1":3,"y1":3,"x2":20,"y2":25}]');
    SELECT box_id INTO v_box FROM detection_box WHERE run_id=v_next;
    reject_review(-20005,v_next,v_user,'ABSENT','[]');
    reject_review(-20006,v_next,v_user,'PRESENT','[{"boxId":-1,"decision":"KEEP"}]');
    p_submit_review(v_next,v_user,'PRESENT','[{"boxId":'||v_box||',"decision":"KEEP"}]',NULL,v_review);
    BEGIN
        INSERT INTO review_item(review_id,box_id,decision) VALUES(v_review,v_box,'KEEP');
        raise_application_error(-20995,'Duplicate reference accepted');
    EXCEPTION WHEN DUP_VAL_ON_INDEX THEN NULL; END;
    BEGIN
        INSERT INTO review_item(review_id,box_id,decision,x2) VALUES(v_review,v_box,'KEEP',5);
        raise_application_error(-20996,'KEEP with coordinates accepted');
    EXCEPTION WHEN OTHERS THEN IF SQLCODE<>-2290 THEN RAISE; END IF; END;
    expect(f_is_archivable(v_task)='Y','fully reviewed archive');
    INSERT INTO detection_run(image_id,run_no,model_id,run_state,started_at)
    VALUES(v_img,2,v_model,'RUNNING',localtimestamp) RETURNING run_id INTO v_next;
    expect(f_is_archivable(v_task) LIKE 'N:%','active rerun');
    p_finish_run(v_next,'[]');
    reject_review(-20003,v_run,v_user,'PRESENT',v_items);
    p_submit_review(v_next,v_user,'UNREADABLE','[]','blur',v_review);
    UPDATE inspection_task SET task_state='ARCHIVED' WHERE task_id=v_task;
    reject_review(-20009,v_next,v_user,'UNREADABLE','[]','blur');
    BEGIN
        UPDATE inspection_task SET task_state='DETECTING' WHERE task_id=v_task;
        raise_application_error(-20993,'Invalid state transition accepted');
    EXCEPTION WHEN OTHERS THEN IF SQLCODE<>-20020 THEN RAISE; END IF; END;
    ROLLBACK TO before_test;
    dbms_output.put_line('PASS review flow, run lifecycle, archive guards, audit rollback and all 11 application errors');
END;
/

