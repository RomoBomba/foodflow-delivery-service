package com.foodflow.common;

import com.foodflow.feedback.ReviewController;
import com.foodflow.identity.AuthController;
import com.foodflow.notification.OrderNotificationController;
import com.foodflow.ordering.CartController;
import com.foodflow.ordering.KitchenOrderController;
import com.foodflow.ordering.OrderController;
import com.foodflow.recommendation.PreferenceController;
import com.foodflow.recommendation.RecommendationController;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice(assignableTypes = {
        AuthController.class,
        OrderNotificationController.class,
        PreferenceController.class,
        RecommendationController.class,
        CartController.class,
        OrderController.class,
        KitchenOrderController.class,
        ReviewController.class
})
public class ApiExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Map<String, Object>> handle(ApiException exception) {
        return ApiErrorResponse.from(exception);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException exception) {
        return ApiErrorResponse.validation(exception, "Проверьте поля запроса");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleConflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "code", "DATA_CONFLICT",
                "message", "Операция конфликтует с существующими данными"
        ));
    }
}
