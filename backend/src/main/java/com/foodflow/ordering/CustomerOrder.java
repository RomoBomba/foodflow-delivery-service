package com.foodflow.ordering;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class CustomerOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "kitchen_id", nullable = false)
    private UUID kitchenId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", nullable = false, length = 64)
    private String requestFingerprint;

    @Column(name = "delivery_address", nullable = false, length = 500)
    private String deliveryAddress;

    @Column(nullable = false, length = 20)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 30)
    private PaymentMethod paymentMethod;

    @OneToOne(mappedBy = "order", cascade = CascadeType.PERSIST, fetch = FetchType.LAZY)
    private OrderPayment payment;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_route", length = 32)
    private DemoDeliveryRoute deliveryRoute;

    @Column(name = "delivery_started_at")
    private Instant deliveryStartedAt;

    @Column(length = 500)
    private String comment;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "total_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalPrice;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "cancellation_reason", length = 500)
    private String cancellationReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerOrder() { }

    public CustomerOrder(
            UUID customerId,
            UUID kitchenId,
            String idempotencyKey,
            String requestFingerprint,
            String deliveryAddress,
            String phone,
            String comment,
            BigDecimal totalPrice,
            PaymentMethod paymentMethod,
            String paymentCardLastFour
    ) {
        this.customerId = customerId;
        this.kitchenId = kitchenId;
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint;
        this.deliveryAddress = deliveryAddress;
        this.phone = phone;
        this.comment = comment;
        this.totalPrice = totalPrice;
        this.status = OrderStatus.CREATED;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
        this.paymentMethod = paymentMethod;
        if (paymentMethod == PaymentMethod.ONLINE_TEST) {
            this.payment = new OrderPayment(this, paymentCardLastFour);
        }
    }

    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public UUID getKitchenId() { return kitchenId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestFingerprint() { return requestFingerprint; }
    public String getDeliveryAddress() { return deliveryAddress; }
    public String getPhone() { return phone; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    OrderPayment getPayment() { return payment; }
    DemoDeliveryRoute getDeliveryRoute() { return deliveryRoute; }
    Instant getDeliveryStartedAt() { return deliveryStartedAt; }
    public String getComment() { return comment; }
    public OrderStatus getStatus() { return status; }
    public BigDecimal getTotalPrice() { return totalPrice; }
    public long getVersion() { return version; }
    public String getCancellationReason() { return cancellationReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void changeStatus(OrderStatus status, String reason) {
        this.status = status;
        this.cancellationReason = reason;
        this.updatedAt = Instant.now();
        if (status == OrderStatus.DELIVERING && deliveryStartedAt == null) {
            deliveryRoute = DemoDeliveryRoute.DISTRICT_V1;
            deliveryStartedAt = updatedAt.truncatedTo(ChronoUnit.MICROS);
        }
        if (status == OrderStatus.CANCELLED && payment != null) {
            payment.refund(updatedAt);
        }
    }

}
