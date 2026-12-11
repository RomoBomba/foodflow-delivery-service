package com.foodflow.recommendation;

import com.foodflow.common.ApiException;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class MealPlanService {
    private static final int DAYS = 3;
    private static final int MAX_ALTERNATIVES = 12;
    private static final Comparator<RecommendationDishResponse> BY_PRICE = Comparator
            .comparing((RecommendationDishResponse candidate) -> candidate.dish().price())
            .thenComparing(candidate -> candidate.dish().id());
    private static final Comparator<RecommendationDishResponse> BY_PREFERENCE = Comparator
            .comparing(RecommendationDishResponse::score, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(BY_PRICE);

    private final RecommendationService recommendations;

    public MealPlanService(RecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    public Plan generate(String email, BigDecimal budget) {
        var ranked = recommendations.mealPlanCandidates(email, budget).stream().sorted(BY_PREFERENCE).toList();
        var cheapest = ranked.stream().sorted(BY_PRICE).toList();
        Map<UUID, Integer> used = new HashMap<>();
        boolean distinct = canComplete(cheapest, used, DAYS, budget, true);
        if (!distinct && !canComplete(cheapest, used, DAYS, budget, false)) {
            throw new ApiException(HttpStatus.CONFLICT, "MEAL_PLAN_UNAVAILABLE",
                    "Не удалось подобрать три порции. Попробуйте увеличить бюджет или проверьте предпочтения.");
        }

        List<RecommendationDishResponse> selected = new ArrayList<>(DAYS);
        BigDecimal remaining = budget;
        for (int day = 0; day < DAYS; day++) {
            for (var candidate : ranked) {
                UUID id = candidate.dish().id();
                int count = used.getOrDefault(id, 0);
                if (count >= capacity(candidate, distinct)) continue;
                BigDecimal after = remaining.subtract(candidate.dish().price());
                if (after.signum() < 0) continue;
                used.put(id, count + 1);
                // Keep the highest ranked choice that leaves enough budget and stock for the other days.
                if (canComplete(cheapest, used, DAYS - day - 1, after, distinct)) {
                    selected.add(candidate);
                    remaining = after;
                    break;
                }
                if (count == 0) used.remove(id);
                else used.put(id, count);
            }
        }
        return new Plan(budget, budget.subtract(remaining), remaining, List.copyOf(selected));
    }

    public List<Plan> alternatives(String email, AlternativesRequest request) {
        var candidates = recommendations.mealPlanCandidates(email, request.budget());
        var byId = candidates.stream().collect(Collectors.toMap(item -> item.dish().id(), Function.identity()));
        int replacing = request.day() - 1;
        Map<UUID, Integer> used = new HashMap<>();
        List<RecommendationDishResponse> selected = new ArrayList<>(DAYS);
        BigDecimal remaining = request.budget();
        for (int index = 0; index < DAYS; index++) {
            UUID id = request.dishIds().get(index);
            var candidate = byId.get(id);
            selected.add(candidate);
            if (index == replacing) continue;
            int quantity = used.merge(id, 1, Integer::sum);
            if (candidate == null || quantity > candidate.dish().availablePortions()) throw stalePlan();
            remaining = remaining.subtract(candidate.dish().price());
        }
        if (remaining.signum() < 0) throw stalePlan();

        UUID replaced = request.dishIds().get(replacing);
        BigDecimal available = remaining;
        return candidates.stream()
                .filter(item -> !item.dish().id().equals(replaced))
                .filter(item -> item.dish().price().compareTo(available) <= 0)
                .filter(item -> used.getOrDefault(item.dish().id(), 0) < item.dish().availablePortions())
                .sorted(Comparator.comparing((RecommendationDishResponse item) -> used.containsKey(item.dish().id()))
                        .thenComparing(BY_PREFERENCE))
                .limit(MAX_ALTERNATIVES)
                .map(item -> {
                    var updated = new ArrayList<>(selected);
                    updated.set(replacing, item);
                    BigDecimal left = available.subtract(item.dish().price());
                    return new Plan(request.budget(), request.budget().subtract(left), left, List.copyOf(updated));
                })
                .toList();
    }

    private static int capacity(RecommendationDishResponse candidate, boolean distinct) {
        return distinct ? 1 : candidate.dish().availablePortions();
    }

    private static boolean canComplete(List<RecommendationDishResponse> cheapest, Map<UUID, Integer> used,
                                       int slots, BigDecimal budget, boolean distinct) {
        if (slots == 0) return true;
        for (var candidate : cheapest) {
            int free = capacity(candidate, distinct) - used.getOrDefault(candidate.dish().id(), 0);
            int take = Math.min(slots, free);
            budget = budget.subtract(candidate.dish().price().multiply(BigDecimal.valueOf(take)));
            if (budget.signum() < 0) return false;
            slots -= take;
            if (slots == 0) return true;
        }
        return false;
    }

    private static ApiException stalePlan() {
        return new ApiException(HttpStatus.CONFLICT, "MEAL_PLAN_STALE",
                "Цена или доступность оставшихся блюд изменилась. Подберите рацион заново.");
    }

    public record BudgetRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal budget) { }

    public record AlternativesRequest(
            @NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal budget,
            @NotNull @Size(min = DAYS, max = DAYS) List<@NotNull UUID> dishIds,
            @Min(1) @Max(DAYS) int day
    ) { }

    /** Items are ordered by day, with one portion per item. */
    public record Plan(BigDecimal budget, BigDecimal total, BigDecimal remaining, List<RecommendationDishResponse> items) { }
}
