package com.foodflow.recommendation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import java.util.Set;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/recommendations")
public class RecommendationController {
    private final RecommendationService service;
    private final MealPlanService mealPlans;

    public RecommendationController(RecommendationService service, MealPlanService mealPlans) {
        this.service = service;
        this.mealPlans = mealPlans;
    }

    @PostMapping("/meal-plan")
    public MealPlanService.Plan mealPlan(
            Authentication authentication,
            @Valid @RequestBody MealPlanService.BudgetRequest request
    ) {
        return mealPlans.generate(authentication.getName(), request.budget());
    }

    @PostMapping("/meal-plan/alternatives")
    public List<MealPlanService.Plan> mealPlanAlternatives(
            Authentication authentication,
            @Valid @RequestBody MealPlanService.AlternativesRequest request
    ) {
        return mealPlans.alternatives(authentication.getName(), request);
    }

    @GetMapping
    public RecommendationResponse get(
            Authentication authentication,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) @Size(max = 100) Set<UUID> dishIds
    ) {
        return service.recommend(authentication.getName(), page, size, dishIds);
    }

    @GetMapping("/order-history")
    public List<OrderHistoryRecommendation> orderHistory(Authentication authentication) {
        return service.recommendFromOrderHistory(authentication.getName());
    }

    @GetMapping("/dishes/{dishId}/compatibility")
    public DishCompatibilityResponse compatibility(
            Authentication authentication,
            @PathVariable UUID dishId
    ) {
        return service.checkCompatibility(authentication.getName(), dishId);
    }
}
