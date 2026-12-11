package com.foodflow.ordering;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum PaymentMethod {
    CASH_ON_DELIVERY,
    ONLINE_TEST;

    @JsonCreator
    public static PaymentMethod fromJson(String value) {
        return valueOf(value);
    }
}
