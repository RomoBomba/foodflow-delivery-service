package com.foodflow.notification;

import com.foodflow.common.ApiException;
import com.foodflow.identity.IdentityQueryService;
import jakarta.validation.constraints.NotNull;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class OrderNotificationService {
    private static final int PAGE_SIZE = 25;
    private static final Channels NO_CHANNELS = new Channels(false, false, false);

    private final JdbcClient jdbc;
    private final IdentityQueryService identity;
    private final ApplicationEventPublisher events;

    public OrderNotificationService(JdbcClient jdbc, IdentityQueryService identity, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.identity = identity;
        this.events = events;
    }

    public enum Kind {
        NEW_ORDER, ACCEPTED, DELIVERING, COMPLETED, CUSTOMER_CANCELLED, KITCHEN_CANCELLED
    }

    public record Channels(@NotNull Boolean email, @NotNull Boolean sms, @NotNull Boolean push) { }

    public record Notification(UUID id, UUID orderId, Kind kind, BigDecimal refundedAmount,
                               Channels simulatedChannels, Instant createdAt, Instant readAt) { }

    public record Feed(List<Notification> items, boolean hasNext) { }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID historyId, UUID recipientId, Kind kind, BigDecimal refundedAmount, Instant timestamp) {
        jdbc.sql("""
                INSERT INTO order_notifications (
                    id, history_id, recipient_id, kind, refunded_amount, email_simulated, sms_simulated, push_simulated, created_at
                )
                SELECT :id, :historyId, u.id, :kind, :refund, COALESCE(p.email_enabled, false),
                       COALESCE(p.sms_enabled, false), COALESCE(p.push_enabled, false), :createdAt
                FROM users u LEFT JOIN notification_preferences p ON p.user_id = u.id
                WHERE u.id = :recipient
                ON CONFLICT (history_id, recipient_id) DO NOTHING
                """)
                .param("id", UUID.randomUUID())
                .param("historyId", historyId)
                .param("recipient", recipientId)
                .param("kind", kind.name())
                .param("refund", refundedAmount, Types.NUMERIC)
                .param("createdAt", timestamp.atOffset(ZoneOffset.UTC))
                .update();
    }

    @Transactional(readOnly = true)
    public Feed feed(String email, int page) {
        List<Notification> rows = jdbc.sql("""
                SELECT n.id, h.order_id, n.kind, n.refunded_amount, n.email_simulated, n.sms_simulated,
                       n.push_simulated, n.created_at, n.read_at
                FROM order_notifications n JOIN order_status_history h ON h.id = n.history_id
                WHERE n.recipient_id = :recipient
                ORDER BY n.created_at DESC, n.id DESC
                LIMIT :limit OFFSET :offset
                """)
                .param("recipient", identity.getUserId(email))
                .param("limit", PAGE_SIZE + 1)
                .param("offset", (long) page * PAGE_SIZE)
                .query((rs, row) -> {
                    OffsetDateTime readAt = rs.getObject("read_at", OffsetDateTime.class);
                    return new Notification(
                            rs.getObject("id", UUID.class),
                            rs.getObject("order_id", UUID.class),
                            Kind.valueOf(rs.getString("kind")),
                            rs.getBigDecimal("refunded_amount"),
                            new Channels(rs.getBoolean("email_simulated"), rs.getBoolean("sms_simulated"),
                                    rs.getBoolean("push_simulated")),
                            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                            readAt == null ? null : readAt.toInstant());
                }).list();
        boolean hasNext = rows.size() > PAGE_SIZE;
        return new Feed(hasNext ? rows.subList(0, PAGE_SIZE) : rows, hasNext);
    }

    @Transactional(readOnly = true)
    public long unreadCount(String email) {
        return jdbc.sql("SELECT count(*) FROM order_notifications WHERE recipient_id = :recipient AND read_at IS NULL")
                .param("recipient", identity.getUserId(email))
                .query(Long.class).single();
    }

    @Transactional
    public void markRead(String email, UUID id) {
        UUID userId = identity.getUserId(email);
        int matched = jdbc.sql("""
                UPDATE order_notifications
                SET read_at = COALESCE(read_at, now())
                WHERE id = :id AND recipient_id = :recipient
                """)
                .param("id", id).param("recipient", userId).update();
        if (matched == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Уведомление не найдено");
        }
        events.publishEvent(new NotificationSignal(Set.of(userId)));
    }

    @Transactional
    public void markAllRead(String email) {
        UUID userId = identity.getUserId(email);
        int updated = jdbc.sql("""
                UPDATE order_notifications
                SET read_at = now()
                WHERE recipient_id = :recipient AND read_at IS NULL
                """)
                .param("recipient", userId).update();
        if (updated > 0) {
            events.publishEvent(new NotificationSignal(Set.of(userId)));
        }
    }

    @Transactional(readOnly = true)
    public Channels settings(String email) {
        return jdbc.sql("SELECT email_enabled, sms_enabled, push_enabled FROM notification_preferences WHERE user_id = :id")
                .param("id", identity.getUserId(email))
                .query((rs, row) -> new Channels(rs.getBoolean(1), rs.getBoolean(2), rs.getBoolean(3)))
                .optional().orElse(NO_CHANNELS);
    }

    @Transactional
    public Channels saveSettings(String email, Channels channels) {
        jdbc.sql("""
                INSERT INTO notification_preferences (user_id, email_enabled, sms_enabled, push_enabled)
                VALUES (:id, :email, :sms, :push)
                ON CONFLICT (user_id) DO UPDATE SET email_enabled = EXCLUDED.email_enabled,
                    sms_enabled = EXCLUDED.sms_enabled, push_enabled = EXCLUDED.push_enabled
                """)
                .param("id", identity.getUserId(email)).param("email", channels.email())
                .param("sms", channels.sms()).param("push", channels.push()).update();
        return channels;
    }
}
