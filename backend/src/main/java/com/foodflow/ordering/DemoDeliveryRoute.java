package com.foodflow.ordering;

import java.util.List;

enum DemoDeliveryRoute {
    DISTRICT_V1("Алексей", 50, List.of(
            new Point(84, 312), new Point(170, 312), new Point(170, 218),
            new Point(336, 218), new Point(336, 122), new Point(540, 122),
            new Point(540, 72)
    ));

    record Point(int x, int y) { }

    final String courierName;
    final int durationSeconds;
    final List<Point> points;

    DemoDeliveryRoute(String courierName, int durationSeconds, List<Point> points) {
        this.courierName = courierName;
        this.durationSeconds = durationSeconds;
        this.points = points;
    }
}
