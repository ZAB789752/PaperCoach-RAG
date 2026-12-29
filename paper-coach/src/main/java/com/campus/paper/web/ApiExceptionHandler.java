package com.campus.paper.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", e.getMessage() == null ? "参数错误" : e.getMessage()));
    }

    @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
    public ResponseEntity<Map<String,String>> conflict(Exception ex) {
        return ResponseEntity.status(409).body(Map.of("error","版本已变化，请保留草稿后刷新并合并"));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String,String>> serviceError(IllegalStateException e){
        String message=String.valueOf(e.getMessage());
        return ResponseEntity.status(502).body(Map.of("error",message.startsWith("百炼") ? message : "服务未能完成，请核对模型配置与返回格式"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> serverError(Exception e) {
        org.slf4j.LoggerFactory.getLogger(getClass()).error("服务异常",e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error","操作未完成，请检查服务状态或输入参数"));
    }
}
