package com.foodflow.identity;

import com.foodflow.common.ApiException;
import com.foodflow.common.ContactValidation;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@Service
public class IdentityQueryService {

    private final UserRepository repository;

    public IdentityQueryService(UserRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public UUID getUserId(String email) {
        return repository.findByEmail(email)
                .map(User::getId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Пользователь не найден"
                ));
    }

    @Transactional(readOnly = true)
    public UserResponse getProfile(String email) {
        return repository.findByEmail(email).map(UserResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Пользователь не найден"));
    }

    @Transactional
    public UserResponse updateProfile(String email, ProfileUpdateRequest request) {
        User user = lockClientProfile(email);
        user.updateProfile(request.firstName(), request.lastName());
        return UserResponse.from(user);
    }

    @Transactional
    public UserResponse updateDeliveryProfile(String email, DeliveryProfileRequest request) {
        User user = lockClientProfile(email);
        if (request.phone() != null) {
            String phoneError = ContactValidation.phoneError(request.phone());
            if (phoneError != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Проверьте телефон",
                        Map.of("fields", Map.of("phone", phoneError)));
            }
        }
        user.updateDeliveryProfile(request.deliveryAddress(), request.phone());
        return UserResponse.from(user);
    }

    private User lockClientProfile(String email) {
        User user = repository.findForUpdateByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Пользователь не найден"));
        if (user.getRole() != UserRole.CLIENT) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Профиль клиента недоступен для этой роли");
        }
        return user;
    }

    @Transactional
    public void lockUser(UUID userId) {
        repository.findByIdForUpdate(userId).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    @Transactional
    public void grantKitchenRole(UUID userId) {
        User user = repository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Владелец кухни не найден"
                ));

        if (user.getRole() != UserRole.CLIENT) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Владелец должен иметь роль клиента"
            );
        }

        user.grantKitchenRole();
    }
}