package com.foodflow.catalog.kitchen;

import java.time.Instant;
import java.util.UUID;

public record KitchenResponse(
        UUID id,
        String name,
        String description,
        String contacts,
        String deliveryArea,
        String pickupAddress,
        KitchenStatus status,
        boolean acceptingOrders,
        Instant createdAt,
        String moderationReason,
        Instant moderatedAt,
        Instant verifiedAt,
        UUID verifiedBy
) {

    public static KitchenResponse from(Kitchen kitchen) {
        return from(kitchen, null);
    }

    static KitchenResponse fromForModeration(Kitchen kitchen) {
        return from(kitchen, kitchen.getVerifiedBy());
    }

    private static KitchenResponse from(Kitchen kitchen, UUID verifiedBy) {
        return new KitchenResponse(
                kitchen.getId(),
                kitchen.getName(),
                kitchen.getDescription(),
                kitchen.getContacts(),
                kitchen.getDeliveryArea(),
                kitchen.getPickupAddress(),
                kitchen.getStatus(),
                kitchen.isAcceptingOrders(),
                kitchen.getCreatedAt(),
                kitchen.getModerationReason(),
                kitchen.getModeratedAt(),
                kitchen.getVerifiedAt(),
                verifiedBy
        );
    }
}