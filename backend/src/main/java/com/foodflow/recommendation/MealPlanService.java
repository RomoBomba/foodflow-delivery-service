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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class MealPlanService {
    private static final int DAYS = 3;
    private static final List<Meal> MEALS = List.of(Meal.values());
    private static final int SLOTS = DAYS * 3;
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
        var candidates = recommendations.mealPlanCandidates(email, budget);
        var selected = distribute(findMostMeals(candidates, budget));
        Map<UUID, Integer> used = new HashMap<>();
        for (var item : selected) {
            if (item != null) used.merge(item.dish().id(), 1, Integer::sum);
        }

        BigDecimal remaining = budget.subtract(total(selected));
        for (int index = 0; index < selected.length; index++) {
            var current = selected[index];
            if (current == null) continue;
            used.merge(current.dish().id(), -1, Integer::sum);
            BigDecimal available = remaining.add(current.dish().price());
            Meal meal = mealAt(index);
            var preferred = candidates.stream()
                    .filter(item -> canUse(item, meal, available, used))
                    .min(preferVariety(used))
                    .orElseThrow();
            selected[index] = preferred;
            used.merge(preferred.dish().id(), 1, Integer::sum);
            remaining = available.subtract(preferred.dish().price());
        }
        return toPlan(budget, selected);
    }

    public List<Plan> alternatives(String email, AlternativesRequest request) {
        var candidates = recommendations.mealPlanCandidates(email, request.budget());
        var byId = candidates.stream().collect(Collectors.toMap(item -> item.dish().id(), Function.identity()));
        int replacing = request.slot() - 1;
        Map<UUID, Integer> used = new HashMap<>();
        var selected = new RecommendationDishResponse[SLOTS];
        BigDecimal remaining = request.budget();
        for (int index = 0; index < SLOTS; index++) {
            UUID id = request.dishIds().get(index);
            if (index == replacing || id == null) continue;
            var candidate = byId.get(id);
            if (candidate == null || !canUse(candidate, mealAt(index), remaining, used)) throw stalePlan();
            used.merge(id, 1, Integer::sum);
            selected[index] = candidate;
            remaining = remaining.subtract(candidate.dish().price());
        }

        UUID replaced = request.dishIds().get(replacing);
        BigDecimal available = remaining;
        return candidates.stream()
                .filter(item -> !item.dish().id().equals(replaced))
                .filter(item -> canUse(item, mealAt(replacing), available, used))
                .sorted(preferVariety(used))
                .limit(MAX_ALTERNATIVES)
                .map(item -> {
                    var updated = selected.clone();
                    updated[replacing] = item;
                    return toPlan(request.budget(), updated);
                })
                .toList();
    }

    private static Allocation findMostMeals(List<RecommendationDishResponse> candidates, BigDecimal budget) {
        Map<MealCounts, Allocation> cheapest = new LinkedHashMap<>();
        cheapest.put(new MealCounts(0, 0, 0), new Allocation(BigDecimal.ZERO, null, null, null));
        for (var candidate : candidates.stream().sorted(BY_PRICE).toList()) {
            var suitable = suitableMeals(candidate);
            int supply = Math.min(candidate.dish().availablePortions(), suitable.size() * DAYS);
            for (int portion = 0; portion < supply; portion++) {
                // Add this portion at most once to each possible count of breakfast, lunch and dinner.
                Map<MealCounts, Allocation> next = new LinkedHashMap<>(cheapest);
                for (var option : cheapest.entrySet()) {
                    BigDecimal price = option.getValue().price().add(candidate.dish().price());
                    if (price.compareTo(budget) > 0) continue;
                    for (Meal meal : suitable) {
                        if (option.getKey().count(meal) == DAYS) continue;
                        MealCounts filled = option.getKey().add(meal);
                        Allocation current = next.get(filled);
                        if (current == null || price.compareTo(current.price()) < 0) {
                            next.put(filled, new Allocation(price, option.getValue(), candidate, meal));
                        }
                    }
                }
                cheapest = next;
            }
        }
        return cheapest.entrySet().stream()
                .filter(option -> option.getKey().total() > 0)
                .min(Comparator.<Map.Entry<MealCounts, Allocation>>comparingInt(option -> option.getKey().total()).reversed()
                        .thenComparing(Comparator.comparingInt((Map.Entry<MealCounts, Allocation> option) -> option.getKey().mealTypes()).reversed())
                        .thenComparing(option -> option.getValue().price()))
                .map(Map.Entry::getValue)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "MEAL_PLAN_UNAVAILABLE",
                        "В пределах бюджета нет подходящих блюд. Попробуйте увеличить бюджет или проверьте предпочтения."));
    }

    private static RecommendationDishResponse[] distribute(Allocation allocation) {
        var selected = new RecommendationDishResponse[SLOTS];
        int[] daySizes = new int[DAYS];
        for (var choice = allocation; choice.item() != null; choice = choice.previous()) {
            int bestDay = -1;
            for (int day = 0; day < DAYS; day++) {
                int slot = day * MEALS.size() + choice.meal().ordinal();
                if (selected[slot] == null && (bestDay == -1 || daySizes[day] < daySizes[bestDay])) bestDay = day;
            }
            selected[bestDay * MEALS.size() + choice.meal().ordinal()] = choice.item();
            daySizes[bestDay]++;
        }
        return selected;
    }

    private static List<Meal> suitableMeals(RecommendationDishResponse item) {
        return switch (item.dish().category().name()) {
            case "Завтраки", "Десерты" -> List.of(Meal.BREAKFAST);
            case "Выпечка" -> List.of(Meal.BREAKFAST, Meal.LUNCH);
            case "Супы" -> List.of(Meal.LUNCH);
            default -> List.of(Meal.LUNCH, Meal.DINNER);
        };
    }

    private static Meal mealAt(int index) {
        return MEALS.get(index % MEALS.size());
    }

    private static boolean canUse(RecommendationDishResponse item, Meal meal, BigDecimal budget, Map<UUID, Integer> used) {
        return used.getOrDefault(item.dish().id(), 0) < item.dish().availablePortions()
                && item.dish().price().compareTo(budget) <= 0
                && suitableMeals(item).contains(meal);
    }

    private static Comparator<RecommendationDishResponse> preferVariety(Map<UUID, Integer> used) {
        return Comparator.comparingInt((RecommendationDishResponse item) -> used.getOrDefault(item.dish().id(), 0))
                .thenComparing(BY_PREFERENCE);
    }

    private static BigDecimal total(RecommendationDishResponse[] selected) {
        BigDecimal total = BigDecimal.ZERO;
        for (var item : selected) {
            if (item != null) total = total.add(item.dish().price());
        }
        return total;
    }

    private static Plan toPlan(BigDecimal budget, RecommendationDishResponse[] selected) {
        BigDecimal total = total(selected);
        var slots = new ArrayList<MealSlot>(SLOTS);
        for (int index = 0; index < SLOTS; index++) {
            slots.add(new MealSlot(index / MEALS.size() + 1, mealAt(index), selected[index]));
        }
        return new Plan(budget, total, budget.subtract(total), List.copyOf(slots));
    }

    private static ApiException stalePlan() {
        return new ApiException(HttpStatus.CONFLICT, "MEAL_PLAN_STALE",
                "Цена или доступность оставшихся блюд изменилась. Подберите рацион заново.");
    }

    private record Allocation(BigDecimal price, Allocation previous, RecommendationDishResponse item, Meal meal) { }

    private record MealCounts(int breakfast, int lunch, int dinner) {
        int count(Meal meal) {
            return switch (meal) {
                case BREAKFAST -> breakfast;
                case LUNCH -> lunch;
                case DINNER -> dinner;
            };
        }

        MealCounts add(Meal meal) {
            return switch (meal) {
                case BREAKFAST -> new MealCounts(breakfast + 1, lunch, dinner);
                case LUNCH -> new MealCounts(breakfast, lunch + 1, dinner);
                case DINNER -> new MealCounts(breakfast, lunch, dinner + 1);
            };
        }

        int total() {
            return breakfast + lunch + dinner;
        }

        int mealTypes() {
            return (int) MEALS.stream().filter(meal -> count(meal) > 0).count();
        }
    }

    public enum Meal { BREAKFAST, LUNCH, DINNER }

    public record BudgetRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal budget) { }

    public record AlternativesRequest(
            @NotNull @DecimalMin("0.01") @Digits(integer = 11, fraction = 2) BigDecimal budget,
            @NotNull @Size(min = SLOTS, max = SLOTS) List<UUID> dishIds,
            @Min(1) @Max(SLOTS) int slot
    ) { }

    public record MealSlot(int day, Meal meal, RecommendationDishResponse item) { }

    public record Plan(BigDecimal budget, BigDecimal total, BigDecimal remaining, List<MealSlot> slots) { }
}
