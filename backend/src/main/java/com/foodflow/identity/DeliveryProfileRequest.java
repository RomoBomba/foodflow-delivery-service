package com.foodflow.identity;

import jakarta.validation.constraints.Size;

public record DeliveryProfileRequest(
        @Size(min = 10, max = 500, message = "Адрес должен содержать от 10 до 500 символов") String deliveryAddress,
        @Size(max = 25, message = "Телефон должен содержать не более 25 символов") String phone
) {
    public DeliveryProfileRequest {
        deliveryAddress = normalize(deliveryAddress);
        phone = normalize(phone);
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
