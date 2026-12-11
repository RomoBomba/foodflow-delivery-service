package com.foodflow.feedback;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Чистые юнит-тесты маппинга агрегата отзывов в ответ (без БД). */
class ReviewSummaryResponseTest {

    private static final UUID DISH = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static ReviewRepository.ReviewAggregate aggregate(Long count, Double average, Long repeatCount, Long responses) {
        return new ReviewRepository.ReviewAggregate() {
            @Override public Long getReviewCount() { return count; }
            @Override public Double getAverageRating() { return average; }
            @Override public Long getRepeatCount() { return repeatCount; }
            @Override public Long getRepeatOrderResponses() { return responses; }
        };
    }

    @Test
    void emptyReturnsNeutralValues() {
        ReviewSummaryResponse empty = ReviewSummaryResponse.empty(DISH);
        assertThat(empty.dishId()).isEqualTo(DISH);
        assertThat(empty.averageRating()).isNull();
        assertThat(empty.reviewCount()).isZero();
        assertThat(empty.repeatOrderPercent()).isNull();
        assertThat(empty.repeatOrderResponses()).isZero();
    }

    @Test
    void nullAggregateFallsBackToEmpty() {
        assertThat(ReviewSummaryResponse.from(DISH, null)).isEqualTo(ReviewSummaryResponse.empty(DISH));
    }

    @Test
    void zeroCountFallsBackToEmpty() {
        assertThat(ReviewSummaryResponse.from(DISH, aggregate(0L, 4.0, 0L, 0L)))
                .isEqualTo(ReviewSummaryResponse.empty(DISH));
    }

    @Test
    void nullCountFallsBackToEmpty() {
        assertThat(ReviewSummaryResponse.from(DISH, aggregate(null, 4.0, 0L, 0L)))
                .isEqualTo(ReviewSummaryResponse.empty(DISH));
    }

    @Test
    void roundsAverageToSingleDecimalHalfUp() {
        ReviewSummaryResponse summary = ReviewSummaryResponse.from(DISH, aggregate(2L, 4.25, 1L, 2L));
        assertThat(summary.averageRating()).isEqualTo(4.3);
        assertThat(summary.reviewCount()).isEqualTo(2L);
    }

    @Test
    void computesRepeatPercentHalfUp() {
        // 2 из 3 → 66.7% → 67
        assertThat(ReviewSummaryResponse.from(DISH, aggregate(3L, 4.0, 2L, 3L)).repeatOrderPercent()).isEqualTo(67);
        // 1 из 3 → 33.3% → 33
        assertThat(ReviewSummaryResponse.from(DISH, aggregate(3L, 4.0, 1L, 3L)).repeatOrderPercent()).isEqualTo(33);
        // 3 из 8 → 37.5% → 38 (half-up)
        assertThat(ReviewSummaryResponse.from(DISH, aggregate(8L, 4.0, 3L, 8L)).repeatOrderPercent()).isEqualTo(38);
    }

    @Test
    void nullAverageStaysNullButPercentStillComputed() {
        ReviewSummaryResponse summary = ReviewSummaryResponse.from(DISH, aggregate(4L, null, 4L, 4L));
        assertThat(summary.averageRating()).isNull();
        assertThat(summary.repeatOrderPercent()).isEqualTo(100);
    }

    @Test
    void nullRepeatCountIsTreatedAsZeroAndResponsesFallbackToCount() {
        ReviewSummaryResponse summary = ReviewSummaryResponse.from(DISH, aggregate(1L, 5.0, null, null));
        assertThat(summary.averageRating()).isEqualTo(5.0);
        assertThat(summary.repeatOrderPercent()).isZero();
        assertThat(summary.repeatOrderResponses()).isEqualTo(1L);
    }
}
