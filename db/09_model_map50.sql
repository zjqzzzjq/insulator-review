-- Run as the project schema owner. Oracle commits DDL implicitly.
-- Recover previously rounded scores only from the matching checkpoint and ONNX digest.
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET DEFINE OFF
SET SQLBLANKLINES ON

DECLARE
    v_precision NUMBER;
    v_scale NUMBER;
    v_count NUMBER;
BEGIN
    SELECT data_precision, data_scale INTO v_precision, v_scale
      FROM user_tab_columns
     WHERE table_name = 'MODEL_VERSION' AND column_name = 'MAP50' AND data_type = 'NUMBER';

    SELECT COUNT(*) INTO v_count FROM model_version WHERE map50 NOT BETWEEN 0 AND 1;
    IF v_count > 0 THEN
        raise_application_error(-20901, 'Check out-of-range MODEL_VERSION.MAP50 values before upgrading');
    END IF;

    IF v_precision IS NOT NULL OR v_scale IS NOT NULL THEN
        EXECUTE IMMEDIATE 'ALTER TABLE model_version MODIFY (map50 NUMBER)';
    END IF;

    SELECT COUNT(*) INTO v_count FROM user_constraints
     WHERE table_name = 'MODEL_VERSION' AND constraint_name = 'CK_MODEL_MAP50';
    IF v_count = 0 THEN
        EXECUTE IMMEDIATE 'ALTER TABLE model_version ADD CONSTRAINT ck_model_map50 CHECK (map50 BETWEEN 0 AND 1)';
    END IF;
END;
/
