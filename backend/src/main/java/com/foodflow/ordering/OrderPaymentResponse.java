package com.foodflow.ordering;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderPaymentResponse(
        Status status,
        BigDecimal amount,
        String cardLastFour,
        Instant paidAt,
        BigDecimal refundedAmount,
        Instant refundedAt,
        KitchenSettlement settlement
) {
    public enum Status { PAID, REFUNDED }

    public record KitchenSettlement(BigDecimal commissionRate, BigDecimal commissionAmount, BigDecimal kitchenAmount) { }

    static OrderPaymentResponse from(CustomerOrder order, boolean includeKitchenSettlement) {
        OrderPayment payment = order.getPayment();
        if (payment == null) return null;

        boolean refunded = payment.refundedAt() != null;
        KitchenSettlement settlement = null;
        if (includeKitchenSettlement && refunded) {
            settlement = new KitchenSettlement(payment.commissionRate(), BigDecimal.ZERO, BigDecimal.ZERO);
        } else if (includeKitchenSettlement && order.getStatus() == OrderStatus.COMPLETED) {
            settlement = new KitchenSettlement(payment.commissionRate(), payment.commissionAmount(), payment.kitchenAmount());
        }

        return new OrderPaymentResponse(refunded ? Status.REFUNDED : Status.PAID,
                payment.amount(), includeKitchenSettlement ? null : payment.cardLastFour(),
                payment.paidAt(), refunded ? payment.amount() : BigDecimal.ZERO,
                payment.refundedAt(), settlement);
    }
}
