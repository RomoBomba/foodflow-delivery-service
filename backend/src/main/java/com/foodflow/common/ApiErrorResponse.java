package com.foodflow.common;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ApiErrorResponse {
    private ApiErrorResponse() { }

    public static ResponseEntity<Map<String, Object>> from(ApiException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", exception.getCode());
        body.put("message", exception.getMessage());
        body.putAll(exception.getDetails());
        return ResponseEntity.status(exception.getStatus()).body(body);
    }

    public static ResponseEntity<Map<String, Object>> validation(
            MethodArgumentNotValidException exception, String message
    ) {
        Map<String, String> fields = new LinkedHashMap<>();
        exception.getBindingResult().getFieldErrors().forEach(error ->
                fields.putIfAbsent(error.getField(), error.getDefaultMessage())
        );
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "VALIDATION_ERROR");
        body.put("message", message);
        body.put("fields", fields);
        return ResponseEntity.badRequest().body(body);
    }
}
