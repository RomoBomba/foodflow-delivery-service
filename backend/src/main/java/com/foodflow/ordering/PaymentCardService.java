package com.foodflow.ordering;

import com.foodflow.common.ApiException;
import com.foodflow.identity.IdentityQueryService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class PaymentCardService {
    private final PaymentCardRepository cards;
    private final IdentityQueryService identity;

    public PaymentCardService(PaymentCardRepository cards, IdentityQueryService identity) {
        this.cards = cards;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public List<PaymentCardResponse> list(String email) {
        return cards.findAllByCustomerIdOrderByCreatedAtDescIdAsc(identity.getUserId(email))
                .stream().map(PaymentCardResponse::from).toList();
    }

    @Transactional
    public PaymentCardResponse save(String email, String lastFour, String expiry) {
        UUID customerId = identity.getUserId(email);
        cards.insertMasked(customerId, lastFour, expiry);
        return cards.findByCustomerIdAndLastFourAndExpiry(customerId, lastFour, expiry)
                .map(PaymentCardResponse::from).orElseThrow();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String requireLastFour(UUID customerId, UUID cardId) {
        return cards.findByIdAndCustomerId(cardId, customerId).map(PaymentCard::lastFour)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_CARD_NOT_FOUND", "Карта не найдена"));
    }
}
