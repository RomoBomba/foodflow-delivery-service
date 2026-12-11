package com.foodflow.ordering;

import java.time.Instant;
import java.util.List;

public record DemoDeliveryResponse(
        String routeId, String courierName, Instant startedAt, int durationSeconds,
        List<DemoDeliveryRoute.Point> route
) {
    static DemoDeliveryResponse from(CustomerOrder order) {
        DemoDeliveryRoute route = order.getDeliveryRoute();
        return route == null ? null : new DemoDeliveryResponse(
                route.name(), route.courierName, order.getDeliveryStartedAt(), route.durationSeconds, route.points);
    }
}
