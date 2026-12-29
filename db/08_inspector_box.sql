CREATE TABLE inspector_box (
    run_id       NUMBER NOT NULL,
    inspector_id NUMBER NOT NULL,
    box_no       NUMBER NOT NULL,
    x1 NUMBER(6) NOT NULL, y1 NUMBER(6) NOT NULL,
    x2 NUMBER(6) NOT NULL, y2 NUMBER(6) NOT NULL,
    saved_at TIMESTAMP(6) DEFAULT SYSTIMESTAMP NOT NULL,
    CONSTRAINT pk_inspector_box PRIMARY KEY (run_id, inspector_id, box_no),
    CONSTRAINT fk_inspector_box_run FOREIGN KEY (run_id) REFERENCES detection_run(run_id) ON DELETE CASCADE,
    CONSTRAINT fk_inspector_box_user FOREIGN KEY (inspector_id) REFERENCES app_user(user_id),
    CONSTRAINT ck_inspector_box_xy CHECK (x1 >= 0 AND y1 >= 0 AND x2 >= x1 + 4 AND y2 >= y1 + 4)
);
