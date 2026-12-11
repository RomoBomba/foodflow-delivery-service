package com.foodflow.ordering;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/payment-cards")
public class PaymentCardController {
    private final PaymentCardService cards;

    public PaymentCardController(PaymentCardService cards) {
        this.cards = cards;
    }

    @GetMapping
    public List<PaymentCardResponse> list(Authentication authentication) {
        return cards.list(authentication.getName());
    }

    @PostMapping
    public PaymentCardResponse save(Authentication authentication, @Valid @RequestBody MaskedCard request) {
        return cards.save(authentication.getName(), request.lastFour(), request.expiry());
    }

    public record MaskedCard(
            @NotNull @Pattern(regexp = "[0-9]{4}") String lastFour,
            @NotNull @Pattern(regexp = "(0[1-9]|1[0-2])/[0-9]{2}") String expiry
    ) {
        @JsonAnySetter
        public void rejectExtraField(String name, Object ignored) {
            throw new IllegalArgumentException("Unexpected field in masked card");
        }
    }
}
