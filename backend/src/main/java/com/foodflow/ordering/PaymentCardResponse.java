package com.foodflow.ordering;

import java.util.UUID;

public record PaymentCardResponse(UUID id, String lastFour, String expiry) {
    static PaymentCardResponse from(PaymentCard card) {
        return new PaymentCardResponse(card.id(), card.lastFour(), card.expiry());
    }
}
