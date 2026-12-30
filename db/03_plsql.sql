WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET DEFINE OFF
CREATE OR REPLACE PROCEDURE p_finish_run(p_run_id NUMBER, p_boxes_json CLOB) IS
    v_task NUMBER;
    v_task_state inspection_task.task_state%TYPE;
    v_state detection_run.run_state%TYPE;
    v_started detection_run.started_at%TYPE;
    v_finished TIMESTAMP;
    v_elapsed INTERVAL DAY(9) TO SECOND;
    v_width NUMBER;
    v_height NUMBER;
    v_array JSON_ARRAY_T;
    v_invalid NUMBER;
    v_item JSON_ELEMENT_T;
    v_box JSON_OBJECT_T;
    FUNCTION numeric_field(field_name VARCHAR2, required BOOLEAN DEFAULT TRUE) RETURN BOOLEAN IS
        field_value JSON_ELEMENT_T := v_box.get(field_name);
    BEGIN
        IF field_value IS NULL OR field_value.is_null() THEN RETURN NOT required; END IF;
        RETURN field_value.is_number();
    END;
BEGIN
    BEGIN
        SELECT i.task_id, i.pixel_width, i.pixel_height INTO v_task, v_width, v_height
        FROM inspection_image i JOIN detection_run r ON r.image_id=i.image_id
        WHERE r.run_id=p_run_id;
        SELECT task_state INTO v_task_state FROM inspection_task WHERE task_id=v_task FOR UPDATE;
        SELECT run_state, started_at INTO v_state, v_started FROM detection_run
        WHERE run_id=p_run_id FOR UPDATE;
    EXCEPTION WHEN NO_DATA_FOUND THEN
        raise_application_error(-20002,'Unknown detection run');
    END;
    IF v_task_state='ARCHIVED' THEN raise_application_error(-20009,'Archived task'); END IF;
    IF v_state<>'RUNNING' OR v_started IS NULL THEN raise_application_error(-20010,'Run is not running'); END IF;

    BEGIN
        IF p_boxes_json IS NULL THEN raise_application_error(-20007,'Missing boxes'); END IF;
        v_array := JSON_ARRAY_T.parse(p_boxes_json);
        FOR i IN 0..v_array.get_size()-1 LOOP
            v_item := v_array.get(i);
            IF NOT v_item.is_object() THEN raise_application_error(-20007,'Expected detection object'); END IF;
            v_box := TREAT(v_item AS JSON_OBJECT_T);
            IF NOT (numeric_field('score') AND numeric_field('x1') AND numeric_field('y1')
                AND numeric_field('x2') AND numeric_field('y2') AND numeric_field('estShedCnt',FALSE))
            THEN raise_application_error(-20007,'Expected numeric detection fields'); END IF;
        END LOOP;
        SELECT count(*) INTO v_invalid
        FROM JSON_TABLE(p_boxes_json,'$[*]' ERROR ON ERROR COLUMNS (
            cls VARCHAR2(32) PATH '$.classCode', score NUMBER PATH '$.score',
            x1 NUMBER PATH '$.x1' NULL ON EMPTY, y1 NUMBER PATH '$.y1' NULL ON EMPTY,
            x2 NUMBER PATH '$.x2' NULL ON EMPTY, y2 NUMBER PATH '$.y2' NULL ON EMPTY, sheds NUMBER PATH '$.estShedCnt' NULL ON EMPTY
        )) b WHERE cls IS NULL OR cls<>'STRING' OR score IS NULL OR score NOT BETWEEN 0 AND 1
            OR x1 IS NULL OR y1 IS NULL OR x2 IS NULL OR y2 IS NULL
            OR x1<>trunc(x1) OR y1<>trunc(y1) OR x2<>trunc(x2) OR y2<>trunc(y2)
            OR x1<0 OR y1<0 OR x2>v_width OR y2>v_height OR x1>=x2 OR y1>=y2
            OR sheds NOT BETWEEN 0 AND 9999 OR sheds<>trunc(sheds);
    EXCEPTION WHEN OTHERS THEN raise_application_error(-20007,'Invalid detection array');
    END;
    IF v_invalid>0 THEN raise_application_error(-20007,'Invalid detection box'); END IF;
    DELETE FROM detection_box WHERE run_id=p_run_id;
    INSERT INTO detection_box(run_id,class_code,score,x1,y1,x2,y2,est_shed_cnt)
    SELECT p_run_id, cls,score,x1,y1,x2,y2,sheds
    FROM JSON_TABLE(p_boxes_json,'$[*]' ERROR ON ERROR COLUMNS (
        cls VARCHAR2(32) PATH '$.classCode', score NUMBER PATH '$.score',
        x1 NUMBER PATH '$.x1' NULL ON EMPTY, y1 NUMBER PATH '$.y1' NULL ON EMPTY, x2 NUMBER PATH '$.x2' NULL ON EMPTY,
        y2 NUMBER PATH '$.y2' NULL ON EMPTY, sheds NUMBER PATH '$.estShedCnt' NULL ON EMPTY
    ));
    v_finished := localtimestamp;
    v_elapsed := v_finished-v_started;
    UPDATE detection_run SET run_state='SUCCESS', finished_at=v_finished, error_msg=NULL,
        elapsed_ms=greatest(0,round(extract(day FROM v_elapsed)*86400000
            +extract(hour FROM v_elapsed)*3600000+extract(minute FROM v_elapsed)*60000
            +extract(second FROM v_elapsed)*1000))
    WHERE run_id=p_run_id;
    UPDATE inspection_task t SET task_state='REVIEWING'
    WHERE t.task_id=v_task AND t.task_state='DETECTING'
      AND NOT EXISTS (SELECT 1 FROM inspection_image i WHERE i.task_id=t.task_id
          AND NOT EXISTS (SELECT 1 FROM detection_run r WHERE r.image_id=i.image_id AND r.run_state='SUCCESS'));
END;
/
CREATE OR REPLACE PROCEDURE p_submit_review(
    p_run_id NUMBER, p_reviewer_id NUMBER, p_verdict VARCHAR2,
    p_items_json CLOB, p_note VARCHAR2, p_review_id OUT NUMBER
) IS
    v_count NUMBER;
    v_image NUMBER;
    v_task NUMBER;
    v_task_state inspection_task.task_state%TYPE;
    v_state detection_run.run_state%TYPE;
    v_width NUMBER;
    v_height NUMBER;
    v_effective NUMBER := 0;
    v_referenced NUMBER := 0;
    v_array JSON_ARRAY_T;
    TYPE seen_type IS TABLE OF BOOLEAN INDEX BY VARCHAR2(64);
    seen seen_type;
    v_key VARCHAR2(64);
    v_entry JSON_ELEMENT_T;
    v_item JSON_OBJECT_T;
    FUNCTION valid_number_or_null(field_name VARCHAR2) RETURN BOOLEAN IS
        field_value JSON_ELEMENT_T := v_item.get(field_name);
    BEGIN
        RETURN field_value IS NULL OR field_value.is_null() OR field_value.is_number();
    END;
BEGIN
    SELECT count(*) INTO v_count FROM app_user WHERE user_id=p_reviewer_id
        AND status='ACTIVE' AND role_code IN ('REVIEWER','ADMIN');
    IF v_count=0 THEN raise_application_error(-20001,'Reviewer permission required'); END IF;
    BEGIN
        SELECT i.image_id,i.task_id,i.pixel_width,i.pixel_height INTO v_image,v_task,v_width,v_height
        FROM detection_run r JOIN inspection_image i ON i.image_id=r.image_id WHERE r.run_id=p_run_id;
        SELECT task_state INTO v_task_state FROM inspection_task WHERE task_id=v_task FOR UPDATE;
        SELECT run_state INTO v_state FROM detection_run WHERE run_id=p_run_id FOR UPDATE;
    EXCEPTION WHEN NO_DATA_FOUND THEN raise_application_error(-20002,'Unknown run');
    END;
    IF v_state<>'SUCCESS' THEN raise_application_error(-20002,'Run has not succeeded'); END IF;
    IF v_task_state='ARCHIVED' THEN raise_application_error(-20009,'Archived task'); END IF;
    SELECT count(*) INTO v_count FROM v_current_run WHERE image_id=v_image AND run_id=p_run_id;
    IF v_count=0 THEN raise_application_error(-20003,'Run superseded'); END IF;
    SELECT count(*) INTO v_count FROM image_review WHERE run_id=p_run_id;
    IF v_count>0 THEN raise_application_error(-20004,'Review already submitted'); END IF;

    BEGIN
        IF p_items_json IS NULL THEN raise_application_error(-20005,'Missing items'); END IF;
        v_array := JSON_ARRAY_T.parse(p_items_json);
    EXCEPTION WHEN OTHERS THEN raise_application_error(-20005,'Invalid review array');
    END;
    IF p_verdict IS NULL OR p_verdict NOT IN ('PRESENT','ABSENT','UNREADABLE')
       OR length(p_note)>1000 THEN raise_application_error(-20008,'Invalid verdict or note'); END IF;
    IF p_verdict='UNREADABLE' AND (trim(p_note) IS NULL OR v_array.get_size()>0) THEN
        raise_application_error(-20008,'Unreadable requires a note and empty items');
    END IF;
    FOR i IN 0..v_array.get_size()-1 LOOP
        v_entry := v_array.get(i);
        IF NOT v_entry.is_object() THEN raise_application_error(-20005,'Expected review object'); END IF;
        v_item := TREAT(v_entry AS JSON_OBJECT_T);
        v_entry := v_item.get('decision');
        IF v_entry IS NULL OR NOT v_entry.is_string() OR length(v_item.get_string('decision'))>8
           OR NOT valid_number_or_null('boxId') THEN raise_application_error(-20005,'Invalid review decision or reference'); END IF;
        v_entry := v_item.get('reasonCode');
        IF v_entry IS NOT NULL AND NOT v_entry.is_null() AND
           (NOT v_entry.is_string() OR length(v_item.get_string('reasonCode'))>32)
        THEN raise_application_error(-20005,'Invalid reason code'); END IF;
        IF NOT (valid_number_or_null('x1') AND valid_number_or_null('y1')
            AND valid_number_or_null('x2') AND valid_number_or_null('y2'))
        THEN raise_application_error(-20007,'Expected numeric review coordinates'); END IF;
    END LOOP;
    FOR item IN (
        SELECT * FROM JSON_TABLE(p_items_json,'$[*]' ERROR ON ERROR COLUMNS (
            box_id NUMBER PATH '$.boxId' NULL ON EMPTY, decision VARCHAR2(8) PATH '$.decision' NULL ON EMPTY,
            x1 NUMBER PATH '$.x1' NULL ON EMPTY,y1 NUMBER PATH '$.y1' NULL ON EMPTY,x2 NUMBER PATH '$.x2' NULL ON EMPTY,y2 NUMBER PATH '$.y2' NULL ON EMPTY,
            reason VARCHAR2(32) PATH '$.reasonCode' NULL ON EMPTY
        ))
    ) LOOP
        IF item.decision IS NULL OR item.decision NOT IN ('KEEP','REJECT','ADJUST','ADD')
           OR (item.decision='ADD' AND item.box_id IS NOT NULL)
           OR (item.decision<>'ADD' AND item.box_id IS NULL) THEN
            raise_application_error(-20005,'Invalid decision or box reference');
        END IF;
        IF item.box_id IS NOT NULL THEN
            SELECT count(*) INTO v_count FROM detection_box WHERE box_id=item.box_id AND run_id=p_run_id;
            IF v_count=0 THEN raise_application_error(-20006,'Box belongs to another run'); END IF;
            v_key := to_char(item.box_id);
            IF seen.exists(v_key) THEN raise_application_error(-20005,'Duplicate box'); END IF;
            seen(v_key):=TRUE;
            v_referenced:=v_referenced+1;
        END IF;
        IF item.decision IN ('ADJUST','ADD') THEN
            IF item.x1 IS NULL OR item.y1 IS NULL OR item.x2 IS NULL OR item.y2 IS NULL
               OR item.x1<0 OR item.y1<0 OR item.x2>v_width OR item.y2>v_height
               OR item.x1>=item.x2 OR item.y1>=item.y2 OR item.x1<>trunc(item.x1)
               OR item.y1<>trunc(item.y1) OR item.x2<>trunc(item.x2) OR item.y2<>trunc(item.y2)
            THEN raise_application_error(-20007,'Invalid original-image coordinates'); END IF;
        ELSIF item.x1 IS NOT NULL OR item.y1 IS NOT NULL OR item.x2 IS NOT NULL OR item.y2 IS NOT NULL THEN
            raise_application_error(-20007,'Unexpected coordinates');
        END IF;
        IF item.decision<>'REJECT' THEN v_effective:=v_effective+1; END IF;
    END LOOP;
    SELECT count(*) INTO v_count FROM detection_box WHERE run_id=p_run_id;
    IF p_verdict<>'UNREADABLE' AND v_referenced<>v_count THEN
        raise_application_error(-20005,'Unreviewed candidates');
    END IF;
    IF (p_verdict='PRESENT' AND v_effective=0) OR (p_verdict='ABSENT' AND v_effective>0) THEN
        raise_application_error(-20008,'Verdict and items disagree');
    END IF;
    INSERT INTO image_review(run_id,reviewer_id,verdict,note_text)
    VALUES(p_run_id,p_reviewer_id,p_verdict,p_note) RETURNING review_id INTO p_review_id;
    INSERT INTO review_item(review_id,box_id,decision,x1,y1,x2,y2,reason_code)
    SELECT p_review_id, box_id,decision,x1,y1,x2,y2,reason
    FROM JSON_TABLE(p_items_json,'$[*]' ERROR ON ERROR COLUMNS (
        box_id NUMBER PATH '$.boxId' NULL ON EMPTY, decision VARCHAR2(8) PATH '$.decision',
        x1 NUMBER PATH '$.x1' NULL ON EMPTY,y1 NUMBER PATH '$.y1' NULL ON EMPTY,x2 NUMBER PATH '$.x2' NULL ON EMPTY,y2 NUMBER PATH '$.y2' NULL ON EMPTY,
        reason VARCHAR2(32) PATH '$.reasonCode' NULL ON EMPTY
    ));
END;
/


CREATE OR REPLACE FUNCTION f_is_archivable(p_task_id NUMBER) RETURN VARCHAR2 IS
    v_state   inspection_task.task_state%TYPE;
    v_total   NUMBER;
    v_no_run  NUMBER;
    v_pending NUMBER;
    v_running NUMBER;
BEGIN
    BEGIN
        SELECT task_state INTO v_state FROM inspection_task WHERE task_id = p_task_id;
    EXCEPTION WHEN NO_DATA_FOUND THEN
        RETURN 'N:任务不存在';
    END;
    IF v_state = 'ARCHIVED' THEN RETURN 'N:任务已归档'; END IF;
    IF v_state <> 'REVIEWING' THEN
        RETURN 'N:任务状态为' || v_state || '，不能归档';
    END IF;

    SELECT COUNT(*) INTO v_total FROM inspection_image WHERE task_id = p_task_id;
    IF v_total = 0 THEN RETURN 'N:任务下没有图片'; END IF;

    -- 每张图都必须有当前成功轮次
    SELECT COUNT(*) INTO v_no_run
    FROM inspection_image i
    WHERE i.task_id = p_task_id
      AND NOT EXISTS (SELECT 1 FROM v_current_run c WHERE c.image_id = i.image_id);
    IF v_no_run > 0 THEN RETURN 'N:还有' || v_no_run || '张图未检测成功'; END IF;

    -- 每张图的当前成功轮次都必须已复核
    SELECT COUNT(*) INTO v_pending
    FROM inspection_image i
    JOIN v_current_run c ON c.image_id = i.image_id
    WHERE i.task_id = p_task_id
      AND NOT EXISTS (SELECT 1 FROM image_review v WHERE v.run_id = c.run_id);
    IF v_pending > 0 THEN RETURN 'N:还有' || v_pending || '张图未复核'; END IF;

    SELECT COUNT(*) INTO v_running
    FROM detection_run r
    JOIN inspection_image i ON i.image_id = r.image_id
    WHERE i.task_id = p_task_id AND r.run_state IN ('PENDING','RUNNING');
    IF v_running > 0 THEN RETURN 'N:还有' || v_running || '个检测未完成'; END IF;

    RETURN 'Y';
END;
/

CREATE OR REPLACE TRIGGER trg_review_audit
AFTER INSERT ON image_review
FOR EACH ROW
BEGIN
    INSERT INTO audit_event (event_id, occurred_at, actor_id, event_type,
                             target_type, target_id, detail_json)
    VALUES (audit_seq.NEXTVAL, SYSTIMESTAMP, :NEW.reviewer_id, 'REVIEW_SUBMIT',
            'IMAGE_REVIEW', :NEW.review_id,
            JSON_OBJECT('run_id' VALUE :NEW.run_id, 'verdict' VALUE :NEW.verdict));
END;
/

CREATE OR REPLACE TRIGGER trg_task_state_guard
BEFORE UPDATE OF task_state ON inspection_task
FOR EACH ROW
BEGIN
    IF NOT (
           (:OLD.task_state = 'DRAFT'     AND :NEW.task_state = 'OPEN')
        OR (:OLD.task_state = 'OPEN'      AND :NEW.task_state IN ('DETECTING','DRAFT'))
        OR (:OLD.task_state = 'DETECTING' AND :NEW.task_state IN ('REVIEWING','OPEN'))
        OR (:OLD.task_state = 'REVIEWING' AND :NEW.task_state IN ('DETECTING','ARCHIVED'))
        OR (:OLD.task_state = 'ARCHIVED'  AND :NEW.task_state = 'REVIEWING')
    ) THEN
        RAISE_APPLICATION_ERROR(-20020,
            '非法状态迁移: ' || :OLD.task_state || ' -> ' || :NEW.task_state);
    END IF;
END;
/

DECLARE
    failures NUMBER;
BEGIN
    SELECT count(*) INTO failures FROM user_errors
    WHERE attribute='ERROR' AND name IN ('P_FINISH_RUN','P_SUBMIT_REVIEW','F_IS_ARCHIVABLE','TRG_REVIEW_AUDIT','TRG_TASK_STATE_GUARD');
    IF failures>0 THEN raise_application_error(-20099,'Compilation failed: inspect USER_ERRORS'); END IF;
END;
/
