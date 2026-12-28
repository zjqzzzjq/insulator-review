package com.insulator.common;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Void>> business(BizException error) {
        int status = error.getCode() == 401 ? 401 : error.getCode() == 403 ? 403 : 200;
        return ResponseEntity.status(status).body(Result.fail(error.getCode(), error.getMessage()));
    }
    @ExceptionHandler({org.springframework.validation.BindException.class, HttpMessageNotReadableException.class,
            IllegalArgumentException.class})
    public ResponseEntity<Result<Void>> invalid(Exception error) {
        return ResponseEntity.badRequest().body(Result.fail(400, "请求参数不合法，请检查输入内容"));
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> tooLarge(MaxUploadSizeExceededException error) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Result.fail(413, "上传总大小超过 200 MB"));
    }
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Result<Void>> database(DataAccessException error) {
        int code = ErrorCode.fromOracle(error);
        LOG.error("Database operation failed, code {}", code, error);
        return ResponseEntity.ok(Result.fail(code, code == 409 ? "数据重复，请检查业务编号或状态" :
                code != 500 ? ErrorCode.message(code) : "数据库操作失败，请检查本机 Oracle 服务和项目 DDL"));
    }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> unexpected(Exception error) {
        LOG.error("Unhandled application error", error);
        return ResponseEntity.ok(Result.fail(500, "系统繁忙，请稍后重试"));
    }
}
