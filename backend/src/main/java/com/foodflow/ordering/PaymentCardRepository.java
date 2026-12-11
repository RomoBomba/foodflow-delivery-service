package com.foodflow.ordering;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentCardRepository extends JpaRepository<PaymentCard, UUID> {
    List<PaymentCard> findAllByCustomerIdOrderByCreatedAtDescIdAsc(UUID customerId);
    Optional<PaymentCard> findByIdAndCustomerId(UUID id, UUID customerId);
    Optional<PaymentCard> findByCustomerIdAndLastFourAndExpiry(UUID customerId, String lastFour, String expiry);

    @Modifying
    @Query(value = """
            INSERT INTO payment_cards (id, customer_id, last_four, expiry, created_at)
            VALUES (gen_random_uuid(), :customerId, :lastFour, :expiry, now())
            ON CONFLICT (customer_id, last_four, expiry) DO NOTHING
            """, nativeQuery = true)
    void insertMasked(@Param("customerId") UUID customerId, @Param("lastFour") String lastFour, @Param("expiry") String expiry);
}
