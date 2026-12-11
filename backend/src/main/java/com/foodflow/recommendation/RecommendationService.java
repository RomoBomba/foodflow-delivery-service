package com.foodflow.recommendation;

import com.foodflow.catalog.dish.CatalogDishResponse;
import com.foodflow.catalog.dish.Dish;
import com.foodflow.catalog.dish.DishPageResponse;
import com.foodflow.catalog.CatalogQueryService;
import com.foodflow.catalog.ingredient.Ingredient;
import com.foodflow.catalog.kitchen.Kitchen;
import com.foodflow.catalog.kitchen.KitchenStatus;
import com.foodflow.common.ApiException;
import com.foodflow.feedback.ReviewQueryService;
import com.foodflow.feedback.ReviewSummaryResponse;
import com.foodflow.identity.IdentityQueryService;
import com.foodflow.ordering.OrderQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class RecommendationService {
    private static final int ORDER_HISTORY_SUGGESTION_LIMIT = 4;
    private static final Comparator<RecommendationDishResponse> BY_PROFILE_SCORE = Comparator
            .comparing(RecommendationDishResponse::score, Comparator.nullsLast(Comparator.reverseOrder()));

    private final PreferenceRepository preferenceRepository;
    private final CatalogQueryService catalog;
    private final IdentityQueryService identityQueryService;
    private final ReviewQueryService reviewQueryService;
    private final OrderQueryService orderQueryService;

    public RecommendationService(
            PreferenceRepository preferenceRepository,
            CatalogQueryService catalog,
            IdentityQueryService identityQueryService,
            ReviewQueryService reviewQueryService,
            OrderQueryService orderQueryService
    ) {
        this.preferenceRepository = preferenceRepository;
        this.catalog = catalog;
        this.identityQueryService = identityQueryService;
        this.reviewQueryService = reviewQueryService;
        this.orderQueryService = orderQueryService;
    }

    @Transactional(readOnly = true)
    public RecommendationResponse recommend(String email, int page, int size) {
        return recommend(email, page, size, null);
    }

    @Transactional(readOnly = true)
    public RecommendationResponse recommend(String email, int page, int size, Set<UUID> dishIds) {
        validatePage(page, size);
        Ranking ranking = rank(identityQueryService.getUserId(email), null, null, null, null, false, dish -> true);
        if (dishIds != null) {
            ranking = new Ranking(ranking.scoringEnabled(), ranking.dishes().stream()
                    .filter(item -> dishIds.contains(item.dish().id())).toList());
        }
        int from = pageStart(page, size, ranking.dishes().size());
        int to = Math.min(from + size, ranking.dishes().size());
        return new RecommendationResponse(
                ranking.scoringEnabled(), page, size,
                ranking.dishes().size(), pageCount(ranking.dishes().size(), size),
                ranking.scoringEnabled() ? null : "Заполните предпочтения, чтобы получить персональный рейтинг блюд.",
                ranking.dishes().subList(from, to)
        );
    }

    @Transactional(readOnly = true)
    public List<OrderHistoryRecommendation> recommendFromOrderHistory(String email) {
        UUID userId = identityQueryService.getUserId(email);
        var orders = orderQueryService.recentCompletedDishesByOrder(userId);
        if (orders.isEmpty()) return List.of();

        var dishFrequency = orders.stream().flatMap(Set::stream)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        var categoriesByDish = catalog.categoryIdsByDish(dishFrequency.keySet());
        var categoryFrequency = orders.stream()
                .flatMap(order -> order.stream().map(categoriesByDish::get).filter(Objects::nonNull).distinct())
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

        var matches = rank(userId, null, null, null, null, true, dish ->
                dishFrequency.containsKey(dish.getId()) || categoryFrequency.containsKey(dish.getCategory().getId())
        ).dishes();
        var orderedBefore = matches.stream()
                .filter(item -> dishFrequency.containsKey(item.dish().id()))
                .sorted(byHistoryFrequency(item -> dishFrequency.get(item.dish().id())))
                .toList();
        var similar = matches.stream()
                .filter(item -> !dishFrequency.containsKey(item.dish().id()))
                .sorted(byHistoryFrequency(item -> categoryFrequency.get(item.dish().category().id())))
                .toList();

        // Give repeat orders and discovery equal space, then fill any unused slots from the other group.
        int repeatLimit = Math.min(orderedBefore.size(),
                Math.max(ORDER_HISTORY_SUGGESTION_LIMIT / 2, ORDER_HISTORY_SUGGESTION_LIMIT - similar.size()));
        return Stream.concat(
                orderedBefore.stream().limit(repeatLimit).map(item -> new OrderHistoryRecommendation(
                        item.dish(), item.score(), OrderHistoryRecommendation.Reason.ORDERED_BEFORE)),
                similar.stream().limit(ORDER_HISTORY_SUGGESTION_LIMIT - repeatLimit).map(item -> new OrderHistoryRecommendation(
                        item.dish(), item.score(), OrderHistoryRecommendation.Reason.SIMILAR_CATEGORY))
        ).toList();
    }

    private static Comparator<RecommendationDishResponse> byHistoryFrequency(
            ToLongFunction<RecommendationDishResponse> frequency
    ) {
        return BY_PROFILE_SCORE
                .thenComparing(Comparator.comparingLong(frequency).reversed())
                .thenComparing(item -> item.dish().price())
                .thenComparing(item -> item.dish().id());
    }

    /** Applies the same personalised score as recommendations while preserving catalog filters and response shape. */
    @Transactional(readOnly = true)
    public DishPageResponse findCatalogSorted(
            String email,
            UUID kitchenId,
            UUID categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            boolean availableOnly,
            int page,
            int size
    ) {
        validatePage(page, size);
        Ranking ranking = rank(identityQueryService.getUserId(email), kitchenId, categoryId, minPrice, maxPrice,
                availableOnly, dish -> true);
        List<RecommendationDishResponse> ordered = new ArrayList<>(ranking.dishes());
        if (!ranking.scoringEnabled()) {
            // With an empty preference profile the specification calls for the ordinary catalog, not an invented score.
            ordered.sort(Comparator
                    .comparing((RecommendationDishResponse item) -> item.dish().price())
                    .thenComparing(item -> item.dish().id()));
        }
        int from = pageStart(page, size, ordered.size());
        int to = Math.min(from + size, ordered.size());
        List<CatalogDishResponse> content = ordered.subList(from, to).stream()
                .map(RecommendationDishResponse::dish)
                .toList();
        return new DishPageResponse(content, page, size, ordered.size(), pageCount(ordered.size(), size));
    }

    @Transactional(readOnly = true)
    public DishCompatibilityResponse checkCompatibility(String email, UUID dishId) {
        UUID userId = identityQueryService.getUserId(email);
        Dish dish = catalog.findDish(dishId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DISH_NOT_FOUND", "Блюдо не найдено"));
        Kitchen kitchen = catalog.findKitchen(dish.getKitchenId()).orElse(null);
        if (dish.isArchived() || kitchen == null || kitchen.getStatus() != KitchenStatus.APPROVED) {
            throw new ApiException(HttpStatus.NOT_FOUND, "DISH_NOT_FOUND", "Блюдо не найдено");
        }
        Preference preference = preferenceRepository.findById(userId).orElse(null);
        if (preference == null) return new DishCompatibilityResponse(dishId, true, null, null);
        for (Ingredient ingredient : dish.getIngredients()) {
            if (preference.getExcludedIngredientIds().contains(ingredient.getId())) {
                return new DishCompatibilityResponse(dishId, false,
                        "Блюдо содержит исключённый ингредиент: " + ingredient.getName(), ingredient.getId());
            }
        }
        return new DishCompatibilityResponse(dishId, true, null, null);
    }

    List<RecommendationDishResponse> mealPlanCandidates(String email, BigDecimal budget) {
        return rank(identityQueryService.getUserId(email), null, null, null, budget, true, dish -> true).dishes();
    }

    private Ranking rank(
            UUID userId,
            UUID kitchenId,
            UUID categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            boolean availableOnly,
            Predicate<Dish> candidate
    ) {
        Preference preference = preferenceRepository.findById(userId).orElse(null);
        Set<UUID> excluded = preference == null ? Set.of() : preference.getExcludedIngredientIds();
        Map<UUID, Kitchen> kitchens = catalog.kitchens().stream()
                .collect(Collectors.toMap(Kitchen::getId, kitchen -> kitchen));

        List<Dish> eligible = catalog.unarchivedDishes().stream()
                .filter(dish -> {
                    Kitchen kitchen = kitchens.get(dish.getKitchenId());
                    return kitchen != null
                            && kitchen.getStatus() == KitchenStatus.APPROVED
                            && (kitchenId == null || kitchenId.equals(kitchen.getId()))
                            && (categoryId == null || categoryId.equals(dish.getCategory().getId()))
                            && (minPrice == null || dish.getPrice().compareTo(minPrice) >= 0)
                            && (maxPrice == null || dish.getPrice().compareTo(maxPrice) <= 0)
                            && (!availableOnly || (kitchen.isAcceptingOrders() && dish.getAvailablePortions() > 0))
                            && dish.getIngredients().stream().map(Ingredient::getId).noneMatch(excluded::contains)
                            && candidate.test(dish);
                })
                .toList();

        boolean scoringEnabled = preference != null && hasActiveCriteria(preference);
        Map<UUID, ReviewSummaryResponse> reviewSummaries = reviewQueryService.summaries(
                eligible.stream().map(Dish::getId).toList());
        List<RecommendationDishResponse> scored = new ArrayList<>();
        for (Dish dish : eligible) {
            Score score = scoringEnabled ? calculate(dish, preference) : new Score(null, List.of());
            scored.add(new RecommendationDishResponse(
                    CatalogDishResponse.from(dish, kitchens.get(dish.getKitchenId()),
                            reviewSummaries.getOrDefault(dish.getId(), ReviewSummaryResponse.empty(dish.getId()))),
                    score.value(), score.explanation()
            ));
        }
        if (scoringEnabled) {
            scored.sort(BY_PROFILE_SCORE.thenComparing(item -> item.dish().id()));
        } else {
            scored.sort(Comparator.comparing(item -> item.dish().id()));
        }
        return new Ranking(scoringEnabled, scored);
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Допустимы page >= 0 и size от 1 до 100");
        }
    }

    private int pageStart(int page, int size, int total) {
        return (int) Math.min((long) page * size, total);
    }

    private int pageCount(int total, int size) {
        return total == 0 ? 0 : (int) Math.ceil((double) total / size);
    }

    private boolean hasActiveCriteria(Preference preference) {
        return !preference.getFavoriteCategoryIds().isEmpty()
                || !preference.getFavoriteIngredientIds().isEmpty()
                || preference.getKcalMin() != null
                || preference.getKcalMax() != null;
    }

    private Score calculate(Dish dish, Preference preference) {
        Boolean categoryMatch = null;
        int ingredientMatches = 0;
        int ingredientCount = 0;
        Boolean kcalMatch = null;
        List<String> explanation = new ArrayList<>();

        if (!preference.getFavoriteCategoryIds().isEmpty()) {
            categoryMatch = preference.getFavoriteCategoryIds().contains(dish.getCategory().getId());
            explanation.add("Любимая категория: " + (categoryMatch ? "совпадает" : "не совпадает"));
        }
        if (!preference.getFavoriteIngredientIds().isEmpty()) {
            Set<UUID> dishIngredients = dish.getIngredients().stream()
                    .map(Ingredient::getId).collect(Collectors.toSet());
            long matches = preference.getFavoriteIngredientIds().stream()
                    .filter(dishIngredients::contains).count();
            ingredientMatches = Math.toIntExact(matches);
            ingredientCount = preference.getFavoriteIngredientIds().size();
            explanation.add("Любимые ингредиенты: " + matches + " из " + preference.getFavoriteIngredientIds().size());
        }
        if (preference.getKcalMin() != null || preference.getKcalMax() != null) {
            kcalMatch = (preference.getKcalMin() == null || dish.getKcalPerPortion() >= preference.getKcalMin())
                    && (preference.getKcalMax() == null || dish.getKcalPerPortion() <= preference.getKcalMax());
            explanation.add("Калорийность: " + (kcalMatch ? "в заданном диапазоне" : "вне диапазона"));
        }
        return new Score(RecommendationScorer.calculate(categoryMatch, ingredientMatches, ingredientCount, kcalMatch), explanation);
    }

    private record Score(Integer value, List<String> explanation) { }
    private record Ranking(boolean scoringEnabled, List<RecommendationDishResponse> dishes) { }
}
