package com.foodflow.ordering;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_cards")
public class PaymentCard {
    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "last_four", nullable = false, length = 4)
    private String lastFour;

    @Column(nullable = false, length = 5)
    private String expiry;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PaymentCard() { }

    UUID id() { return id; }
    String lastFour() { return lastFour; }
    String expiry() { return expiry; }
}
