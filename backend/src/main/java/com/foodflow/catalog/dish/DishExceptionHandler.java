package com.foodflow.catalog.dish;

import com.foodflow.common.ApiErrorResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestControllerAdvice(assignableTypes = {
        KitchenDishController.class,
        CatalogController.class
})
public class DishExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidation(
            MethodArgumentNotValidException exception
    ) {
        return ApiErrorResponse.validation(exception, "Проверьте поля блюда");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> handleStatus(
            ResponseStatusException exception
    ) {
        return ResponseEntity.status(exception.getStatusCode())
                .body(Map.of(
                        "code", "DISH_REQUEST_REJECTED",
                        "message", exception.getReason() == null
                                ? "Запрос отклонён"
                                : exception.getReason()
                ));
    }
}