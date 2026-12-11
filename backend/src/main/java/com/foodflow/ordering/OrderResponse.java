package com.foodflow.ordering;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        String orderNumber,
        UUID customerId,
        UUID kitchenId,
        String deliveryAddress,
        String phone,
        PaymentMethod paymentMethod,
        OrderPaymentResponse payment,
        DemoDeliveryResponse delivery,
        String comment,
        OrderStatus status,
        long version,
        BigDecimal totalPrice,
        String cancellationReason,
        Instant createdAt,
        Instant updatedAt,
        List<OrderItemResponse> items,
        List<OrderHistoryResponse> history
) { }
