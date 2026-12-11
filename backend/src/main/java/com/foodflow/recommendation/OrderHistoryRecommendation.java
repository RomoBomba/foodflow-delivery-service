package com.foodflow.recommendation;

import com.foodflow.catalog.dish.CatalogDishResponse;

public record OrderHistoryRecommendation(CatalogDishResponse dish, Integer score, Reason reason) {
    public enum Reason {
        ORDERED_BEFORE,
        SIMILAR_CATEGORY
    }
}
