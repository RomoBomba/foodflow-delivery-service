package com.foodflow.identity;

import jakarta.validation.constraints.Size;

public record ProfileUpdateRequest(
        @Size(max = 80, message = "Имя должно содержать не более 80 символов") String firstName,
        @Size(max = 80, message = "Фамилия должна содержать не более 80 символов") String lastName
) {
    public ProfileUpdateRequest {
        firstName = normalize(firstName);
        lastName = normalize(lastName);
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
