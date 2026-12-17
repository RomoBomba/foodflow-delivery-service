package com.foodflow.catalog.kitchen;

import com.foodflow.common.ApiErrorResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestControllerAdvice(assignableTypes = {
        KitchenController.class,
        AdminKitchenController.class
})
public class KitchenExceptionHandler {

    @ExceptionHandler(com.foodflow.common.ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApi(com.foodflow.common.ApiException exception) {
        return ApiErrorResponse.from(exception);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidation(
            MethodArgumentNotValidException exception
    ) {
        return ApiErrorResponse.validation(exception, "Проверьте поля заявки");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> handleStatus(
            ResponseStatusException exception
    ) {
        return ResponseEntity.status(exception.getStatusCode())
                .body(Map.of(
                        "code", "KITCHEN_REQUEST_REJECTED",
                        "message", exception.getReason() == null
                                ? "Запрос отклонён"
                                : exception.getReason()
                ));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> handleConflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "code", "DATA_CONFLICT",
                "message", "Заявка конфликтует с существующими данными"
        ));
    }
}