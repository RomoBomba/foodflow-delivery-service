package com.foodflow.identity;

import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        UserRole role,
        String firstName,
        String lastName,
        String deliveryAddress,
        String phone
) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getRole(), user.getFirstName(), user.getLastName(),
                user.getDeliveryAddress(), user.getDeliveryPhone());
    }
}