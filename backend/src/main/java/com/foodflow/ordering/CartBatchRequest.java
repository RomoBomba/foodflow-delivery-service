package com.foodflow.ordering;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CartBatchRequest(
        @NotNull @Size(min = 1, max = 30) List<@NotNull @Valid Item> items,
        Boolean confirmReplaceKitchen
) {
    public CartBatchRequest {
        confirmReplaceKitchen = Boolean.TRUE.equals(confirmReplaceKitchen);
    }

    public record Item(
            @NotNull UUID dishId,
            @Min(1) @Max(99) int quantity,
            @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal expectedUnitPrice
    ) { }
}
