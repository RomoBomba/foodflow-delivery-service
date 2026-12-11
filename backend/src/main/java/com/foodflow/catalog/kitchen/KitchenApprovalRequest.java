package com.foodflow.catalog.kitchen;

import jakarta.validation.constraints.Size;

public record KitchenApprovalRequest(
        boolean kitchenDetailsVerified,
        boolean contactsVerified,
        boolean deliveryAreaVerified,
        @Size(max = 240) String legacyPickupAddress
) {
    boolean complete() {
        return kitchenDetailsVerified && contactsVerified && deliveryAreaVerified;
    }
}
