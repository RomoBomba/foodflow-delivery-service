package com.foodflow.ordering;

import com.foodflow.common.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class OrderQueryService {
    private static final int RECENT_ORDER_LIMIT = 20;

    private final OrderRepository orders;
    private final OrderItemRepository items;
    public OrderQueryService(OrderRepository orders, OrderItemRepository items) {
        this.orders = orders;
        this.items = items;
    }

    @Transactional(readOnly = true)
    public void requireOwnedOrder(UUID orderId, UUID userId) {
        if (orders.findByIdAndCustomerId(orderId, userId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Заказ не найден");
        }
    }

    @Transactional(readOnly = true)
    public List<Set<UUID>> recentCompletedDishesByOrder(UUID userId) {
        var orderIds = orders.findRecentIdsByCustomerAndStatus(
                userId, OrderStatus.COMPLETED, PageRequest.of(0, RECENT_ORDER_LIMIT));
        if (orderIds.isEmpty()) return List.of();

        var dishesByOrder = items.findAllByOrderIdIn(orderIds).stream()
                .collect(Collectors.groupingBy(OrderItem::getOrderId,
                        Collectors.mapping(OrderItem::getDishId, Collectors.toUnmodifiableSet())));
        return List.copyOf(dishesByOrder.values());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<OrderItem> completedItemsForReview(UUID orderId, UUID userId) {
        CustomerOrder order = orders.findByIdAndCustomerForUpdate(orderId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Заказ не найден"));
        if (order.getStatus() != OrderStatus.COMPLETED) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_COMPLETED", "Оставить отзыв можно только по выполненному заказу");
        }
        return items.findAllByOrderId(orderId);
    }
}
