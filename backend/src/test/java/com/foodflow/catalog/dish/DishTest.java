package com.foodflow.catalog.dish;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Чистые юнит-тесты логики остатков блюда: резерв, возврат порций, архив (без БД). */
class DishTest {

    private Dish dishWith(int portions) {
        DishCreateRequest request = new DishCreateRequest(
                "Суп", "Описание", null, Set.of(),
                BigDecimal.valueOf(250), 300, 200, portions, null);
        return new Dish(UUID.randomUUID(), null, Set.of(), request);
    }

    @Test
    void reserveDecreasesFreePortions() {
        Dish dish = dishWith(10);
        dish.reservePortions(3);
        assertThat(dish.getAvailablePortions()).isEqualTo(7);
    }

    @Test
    void reserveRejectsZeroAndNegativeQuantity() {
        Dish dish = dishWith(10);
        assertThatThrownBy(() -> dish.reservePortions(0)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> dish.reservePortions(-1)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reserveRejectsMoreThanAvailableWithoutChangingStock() {
        Dish dish = dishWith(3);
        assertThatThrownBy(() -> dish.reservePortions(4)).isInstanceOf(IllegalStateException.class);
        assertThat(dish.getAvailablePortions()).isEqualTo(3); // остаток не тронут
    }

    @Test
    void releaseReturnsPortionsBack() {
        Dish dish = dishWith(10);
        dish.reservePortions(3);
        dish.releasePortions(3);
        assertThat(dish.getAvailablePortions()).isEqualTo(10);
    }

    @Test
    void releaseRejectsZeroAndNegativeQuantity() {
        Dish dish = dishWith(10);
        assertThatThrownBy(() -> dish.releasePortions(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dish.releasePortions(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void newDishIsNotArchivedAndArchiveMarksIt() {
        Dish dish = dishWith(10);
        assertThat(dish.isArchived()).isFalse();
        dish.archive();
        assertThat(dish.isArchived()).isTrue();
    }
}
