package com.foodflow.identity;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final IdentityQueryService identity;

    public AuthController(IdentityQueryService identity) {
        this.identity = identity;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken csrfToken) {
        return Map.of(
                "token", csrfToken.getToken(),
                "headerName", csrfToken.getHeaderName()
        );
    }

    @GetMapping("/me")
    public UserResponse me(Authentication authentication) {
        return identity.getProfile(authentication.getName());
    }

    @PutMapping("/me/profile")
    public UserResponse updateProfile(Authentication authentication, @Valid @RequestBody ProfileUpdateRequest request) {
        return identity.updateProfile(authentication.getName(), request);
    }

    @PutMapping("/me/delivery")
    public UserResponse updateDelivery(Authentication authentication, @Valid @RequestBody DeliveryProfileRequest request) {
        return identity.updateDeliveryProfile(authentication.getName(), request);
    }
}