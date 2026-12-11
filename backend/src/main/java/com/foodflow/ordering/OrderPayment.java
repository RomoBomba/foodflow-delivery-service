package com.foodflow.ordering;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_payments")
public class OrderPayment {
    private static final BigDecimal COMMISSION_RATE = new BigDecimal("0.10");

    @Id
    @Column(name = "order_id")
    private UUID orderId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private CustomerOrder order;

    @Column(nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "commission_rate", nullable = false, precision = 5, scale = 4, updatable = false)
    private BigDecimal commissionRate;

    @Column(name = "commission_amount", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal commissionAmount;

    @Column(name = "kitchen_amount", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal kitchenAmount;

    @Column(name = "card_last_four", length = 4, updatable = false)
    private String cardLastFour;

    @Column(name = "paid_at", nullable = false, updatable = false)
    private Instant paidAt;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    protected OrderPayment() { }

    OrderPayment(CustomerOrder order, String cardLastFour) {
        this.order = order;
        this.cardLastFour = cardLastFour;
        amount = order.getTotalPrice();
        commissionRate = COMMISSION_RATE;
        commissionAmount = amount.multiply(commissionRate).setScale(2, RoundingMode.HALF_UP);
        kitchenAmount = amount.subtract(commissionAmount);
        paidAt = order.getCreatedAt();
    }

    void refund(Instant time) {
        if (refundedAt != null) {
            throw new IllegalStateException("Order payment has already been refunded");
        }
        refundedAt = time;
    }

    BigDecimal amount() { return amount; }
    BigDecimal commissionRate() { return commissionRate; }
    BigDecimal commissionAmount() { return commissionAmount; }
    BigDecimal kitchenAmount() { return kitchenAmount; }
    String cardLastFour() { return cardLastFour; }
    Instant paidAt() { return paidAt; }
    Instant refundedAt() { return refundedAt; }
}
