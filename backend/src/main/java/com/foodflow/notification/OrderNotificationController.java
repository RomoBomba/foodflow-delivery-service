package com.foodflow.notification;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
public class OrderNotificationController {
    private final OrderNotificationService service;

    public OrderNotificationController(OrderNotificationService service) {
        this.service = service;
    }

    @GetMapping
    public OrderNotificationService.Feed feed(Authentication auth, @RequestParam(defaultValue = "0") @Min(0) int page) {
        return service.feed(auth.getName(), page);
    }

    @GetMapping("/unread")
    public Map<String, Long> unread(Authentication auth) {
        return Map.of("count", service.unreadCount(auth.getName()));
    }

    @PutMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(Authentication auth, @PathVariable UUID id) {
        service.markRead(auth.getName(), id);
    }

    @PutMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead(Authentication auth) {
        service.markAllRead(auth.getName());
    }

    @GetMapping("/settings")
    public OrderNotificationService.Channels settings(Authentication auth) {
        return service.settings(auth.getName());
    }

    @PutMapping("/settings")
    public OrderNotificationService.Channels saveSettings(Authentication auth,
                                                          @Valid @RequestBody OrderNotificationService.Channels channels) {
        return service.saveSettings(auth.getName(), channels);
    }
}
