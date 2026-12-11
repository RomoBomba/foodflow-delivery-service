package com.foodflow;

import com.foodflow.catalog.dish.*;
import com.foodflow.catalog.kitchen.*;
import com.foodflow.common.ApiException;
import com.foodflow.feedback.*;
import com.foodflow.ordering.*;
import com.foodflow.recommendation.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=8")
@AutoConfigureMockMvc
class BackendApplicationTests {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired CartService carts;
    @Autowired OrderService orders;
    @Autowired PaymentCardService paymentCards;
    @Autowired DishService dishes;
    @Autowired KitchenService kitchens;
    @Autowired KitchenModerationService moderation;
    @Autowired PreferenceService preferences;
    @Autowired RecommendationService recommendations;
    @Autowired MealPlanService mealPlans;
    @Autowired ReviewService reviews;
    @Autowired ReviewQueryService reviewQueries;
    @Autowired CatalogService catalog;
    @Autowired PlatformTransactionManager transactions;
    @Autowired PasswordEncoder passwords;
    @Autowired MockMvc mvc;

    private UUID clientId;
    private UUID kitchenId;
    private UUID dishId;
    private UUID otherDishId;
    private UUID categoryId;
    private UUID ingredientId;
    private static final String CLIENT = "client@example.test";
    private static final String OTHER = "other@example.test";
    private static final String OWNER = "kitchen@example.test";
    private static final String ADMIN = "admin@example.test";
    private static final String PASSWORD = "test-password-123";
    private static String passwordHash;

    @BeforeEach
    void fixtures() {
        // Only the disposable Testcontainers database is ever cleaned.
        jdbc.execute("TRUNCATE users CASCADE");
        if (passwordHash == null) passwordHash = passwords.encode(PASSWORD);
        clientId = insertUser(CLIENT, "CLIENT");
        insertUser(OTHER, "CLIENT");
        UUID ownerId = insertUser(OWNER, "KITCHEN");
        insertUser(ADMIN, "ADMIN");
        categoryId = jdbc.queryForObject("SELECT id FROM categories ORDER BY id LIMIT 1", UUID.class);
        ingredientId = jdbc.queryForObject("SELECT id FROM ingredients ORDER BY id LIMIT 1", UUID.class);
        kitchenId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status,
                                     accepting_orders, created_at)
                VALUES (?, ?, 'Кухня', 'Описание', 'Контакты', 'Район', 'APPROVED', true, now())
                """, kitchenId, ownerId);
        dishId = dish(10);
        otherDishId = dish(10);
    }

    private UUID insertUser(String email, String role) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users VALUES (?, ?, ?, ?, now())", id, email, passwordHash, role);
        return id;
    }

    private UUID dish(int stock) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO dishes(id, kitchen_id, category_id, name, description, price, weight_grams,
                                   kcal_per_portion, available_portions, archived, created_at)
                VALUES (?, ?, ?, 'Суп', 'Описание супа', 100.00, 300, 250, ?, false, now())
                """, id, kitchenId, categoryId, stock);
        jdbc.update("INSERT INTO dish_ingredients VALUES (?, ?)", id, ingredientId);
        return id;
    }

    private OrderCreateRequest request(UUID dish) {
        return request(dish, PaymentMethod.CASH_ON_DELIVERY);
    }

    private OrderCreateRequest request(UUID dish, PaymentMethod method) {
        UUID cardId = method == PaymentMethod.ONLINE_TEST ? paymentCards.save(CLIENT, "0123", "08/30").id() : null;
        return new OrderCreateRequest("Санкт-Петербург, улица Тестовая, 10", "+7 (999) 123-45-67", null,
                List.of(new OrderLineRequest(dish, 1)), false, null, method, cardId);
    }

    private OrderResponse checkout(String email, String key) {
        return checkout(email, key, PaymentMethod.CASH_ON_DELIVERY);
    }

    private OrderResponse checkout(String email, String key, PaymentMethod method) {
        carts.add(email, new CartItemRequest(dishId, 1, false));
        return create(email, key, request(dishId, method));
    }

    private OrderResponse create(String email, String key, OrderCreateRequest request) {
        return orders.create(email, key, request).order();
    }

    private String reservationStatus(OrderResponse order) {
        return jdbc.queryForObject("SELECT status FROM reservations WHERE order_item_id = ?",
                String.class, order.items().getFirst().id());
    }

    private int stock() {
        return jdbc.queryForObject("SELECT available_portions FROM dishes WHERE id = ?", Integer.class, dishId);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private void conflict(String code, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getCode()).isEqualTo(code));
    }

    private <T> T transaction(Supplier<T> action) {
        return new TransactionTemplate(transactions).execute(status -> action.get());
    }

    private void awaitBlockedTransaction() {
        await().atMost(Duration.ofSeconds(10)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM pg_stat_activity
                WHERE datname = current_database() AND cardinality(pg_blocking_pids(pid)) > 0
                """, Integer.class) > 0);
    }

    private Object outcome(Callable<?> action) throws Exception {
        try { return action.call(); }
        catch (ApiException error) { return error.getCode(); }
    }

    private List<Object> race(Callable<?> first, Callable<?> second) throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            var a = executor.submit(() -> { ready.countDown(); start.await(10, TimeUnit.SECONDS); return outcome(first); });
            var b = executor.submit(() -> { ready.countDown(); start.await(10, TimeUnit.SECONDS); return outcome(second); });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
        }
    }

    @Test
    void cleanDatabaseMigratesAndValidatesSchema() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success", Integer.class))
                .isEqualTo(19);
        assertThat(count("categories")).isPositive();
        assertThat(count("ingredients")).isPositive();
    }

    @ParameterizedTest
    @CsvSource({"false,archive", "true,archive", "false,stock", "true,stock", "false,price", "true,price"})
    void cartUsesDishStateCommittedWhileWaitingForKitchen(boolean update, String change) throws Exception {
        if (update) carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<Object> pending = transaction(() -> {
                jdbc.queryForObject("SELECT id FROM kitchens WHERE id = ? FOR UPDATE", UUID.class, kitchenId);
                Future<Object> future = executor.submit(() -> outcome(() -> update
                        ? carts.updateQuantity(CLIENT, dishId, 2)
                        : carts.add(CLIENT, new CartItemRequest(dishId, 1, false))));
                awaitBlockedTransaction();
                switch (change) {
                    case "archive" -> jdbc.update("UPDATE dishes SET archived = true WHERE id = ?", dishId);
                    case "stock" -> jdbc.update("UPDATE dishes SET available_portions = 0 WHERE id = ?", dishId);
                    case "price" -> jdbc.update("UPDATE dishes SET price = 150 WHERE id = ?", dishId);
                    default -> throw new AssertionError(change);
                }
                return future;
            });
            Object result = pending.get(20, TimeUnit.SECONDS);
            switch (change) {
                case "archive" -> assertThat(result).isEqualTo("DISH_ARCHIVED");
                case "stock" -> assertThat(result).isEqualTo("INSUFFICIENT_STOCK");
                case "price" -> {
                    CartResponse response = (CartResponse) result;
                    assertThat(response.items().getFirst().currentPrice()).isEqualByComparingTo("150.00");
                    assertThat(response.items().getFirst().priceAtAdd()).isEqualByComparingTo(update ? "100.00" : "150.00");
                }
            }
        }
    }

    @Test
    void distinctMultilineDetailsCannotReuseKey() {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        var first = new OrderCreateRequest("Адрес доставки\n79991111111", "79992222222", "Комментарий",
                request(dishId).items(), false, null);
        var collision = new OrderCreateRequest("Адрес доставки", "79991111111", "79992222222\nКомментарий",
                request(dishId).items(), false, null);
        create(CLIENT, "multiline-key", first);
        conflict("IDEMPOTENCY_KEY_REUSED", () -> create(CLIENT, "multiline-key", collision));
        assertThat(count("orders")).isEqualTo(1);
        assertThat(stock()).isEqualTo(9);
    }

    @Test
    void retryAfterWaitingReturnsOrderEvenWhenCartWasRefilled() throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<OrderResponse> pending = transaction(() -> {
                jdbc.queryForObject("SELECT id FROM carts WHERE user_id = ? FOR UPDATE", UUID.class, clientId);
                Future<OrderResponse> future = executor.submit(() -> create(CLIENT, "refilled-key", request(dishId)));
                awaitBlockedTransaction();
                create(CLIENT, "refilled-key", request(dishId));
                carts.add(CLIENT, new CartItemRequest(otherDishId, 1, false));
                return future;
            });
            assertThat(pending.get(20, TimeUnit.SECONDS).items().getFirst().dishId()).isEqualTo(dishId);
            assertThat(carts.get(CLIENT).items()).singleElement().satisfies(item -> assertThat(item.dishId()).isEqualTo(otherDishId));
            assertThat(count("orders")).isEqualTo(1);
            assertThat(stock()).isEqualTo(9);
        }
    }

    @Test
    void onlyOneCustomerCanBuyLastPortion() throws Exception {
        jdbc.update("UPDATE dishes SET available_portions = 1 WHERE id = ?", dishId);
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        carts.add(OTHER, new CartItemRequest(dishId, 1, false));
        var results = race(() -> create(CLIENT, "last-first", request(dishId)),
                () -> create(OTHER, "last-second", request(dishId)));
        assertThat(results.stream().filter(OrderResponse.class::isInstance)).hasSize(1);
        assertThat(results).contains("INSUFFICIENT_STOCK");
        assertThat(stock()).isZero();
        assertThat(count("orders")).isEqualTo(1);
        assertThat(count("cart_items")).isEqualTo(1);
    }

    @Test
    void parallelIdenticalRequestsReserveOnce() throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        var results = race(() -> create(CLIENT, "parallel-key", request(dishId)),
                () -> create(CLIENT, "parallel-key", request(dishId)));
        assertThat(results).allMatch(OrderResponse.class::isInstance);
        assertThat(((OrderResponse) results.get(0)).id()).isEqualTo(((OrderResponse) results.get(1)).id());
        assertThat(stock()).isEqualTo(9);
        assertThat(count("orders")).isEqualTo(1);
        assertThat(count("order_status_history")).isEqualTo(1);
        assertThat(count("cart_items")).isZero();
    }

    @Test
    void keyCannotBeReusedWithChangedPayloadAndIsScopedToCustomer() {
        var original = checkout(CLIENT, "shared-key");
        conflict("IDEMPOTENCY_KEY_REUSED", () -> create(CLIENT, "shared-key", request(otherDishId)));
        assertThat(create(CLIENT, "shared-key", request(dishId)).id()).isEqualTo(original.id());
        assertThat(checkout(OTHER, "shared-key").id()).isNotEqualTo(original.id());
    }

    @Test
    void paymentCardsArePrivateDeduplicatedAndStoreOnlyMaskedDetails() throws Exception {
        var cardRequest = post("/api/payment-cards").with(user(CLIENT).roles("CLIENT")).with(csrf())
                .contentType("application/json");
        String masked = """
                {"lastFour":"0123","expiry":"08/30"}
                """;
        mvc.perform(cardRequest.content(masked)).andExpect(status().isOk())
                .andExpect(jsonPath("lastFour").value("0123")).andExpect(jsonPath("expiry").value("08/30"));
        mvc.perform(cardRequest.content(masked)).andExpect(status().isOk());
        mvc.perform(cardRequest.content("""
                {"lastFour":"0123","expiry":"08/30","cvv":"000"}
                """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("INVALID_REQUEST"));
        mvc.perform(cardRequest.content("""
                {"lastFour":"0123","expiry":"19/30"}
                """)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/payment-cards").with(user(CLIENT).roles("CLIENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/payment-cards").with(user(OTHER).roles("CLIENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/payment-cards").with(user(OWNER).roles("KITCHEN"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/payment-cards")).andExpect(status().isUnauthorized());
        assertThat(count("payment_cards")).isOne();
    }

    @Test
    void onlineCheckoutRequiresAnOwnedCardBeforeCreatingOrderOrReserve() throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        var foreignCard = paymentCards.save(OTHER, "4567", "08/30");
        String body = """
                {"deliveryAddress":"Учебная улица, дом 10","phone":"79991234567",
                 "items":[{"dishId":"%s","quantity":1}],"paymentMethod":"ONLINE_TEST","paymentCardId":%s}
                """;
        var checkout = post("/api/orders").with(user(CLIENT).roles("CLIENT")).with(csrf())
                .header("Idempotency-Key", "select-own-card").contentType("application/json");
        mvc.perform(checkout.content(body.formatted(dishId, "null")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("PAYMENT_CARD_REQUIRED"));
        mvc.perform(checkout.content(body.formatted(dishId, "\"" + foreignCard.id() + "\"")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("code").value("PAYMENT_CARD_NOT_FOUND"));
        assertThat(count("orders")).isZero();
        assertThat(count("order_payments")).isZero();
        assertThat(stock()).isEqualTo(10);
        assertThat(carts.get(CLIENT).items()).hasSize(1);
    }

    @Test
    void testPaymentSettlesForKitchenAfterCompletionAndCheckoutReplaysSafely() throws Exception {
        jdbc.update("UPDATE dishes SET price = 750.05 WHERE id = ?", dishId);
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        var card = paymentCards.save(CLIENT, "0123", "08/30");
        String body = """
                {"deliveryAddress":"Учебная улица, дом 10","phone":"79991234567",
                 "items":[{"dishId":"%s","quantity":1}],"paymentMethod":"ONLINE_TEST","paymentCardId":"%s"}
                """.formatted(dishId, card.id());
        var checkout = post("/api/orders").with(user(CLIENT).roles("CLIENT")).with(csrf())
                .header("Idempotency-Key", "online-checkout").contentType("application/json");
        mvc.perform(checkout.content(body)).andExpect(status().isCreated())
                .andExpect(jsonPath("version").value(0))
                .andExpect(jsonPath("payment.status").value("PAID"))
                .andExpect(jsonPath("payment.amount").value(750.05))
                .andExpect(jsonPath("payment.cardLastFour").value("0123"))
                .andExpect(jsonPath("payment.settlement").doesNotExist());
        OrderResponse order = orders.getMyOrders(CLIENT).getFirst();
        assertThat(orders.getKitchenOrders(OWNER).getFirst().payment().settlement()).isNull();
        assertThat(reservationStatus(order)).isEqualTo("ACTIVE");

        mvc.perform(checkout.content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("id").value(order.id().toString()));
        mvc.perform(checkout.content(body.replace("ONLINE_TEST", "CASH_ON_DELIVERY")))
                .andExpect(status().isConflict()).andExpect(jsonPath("code").value("IDEMPOTENCY_KEY_REUSED"));
        var anotherCard = paymentCards.save(CLIENT, "9999", "09/30");
        mvc.perform(checkout.content(body.replace(card.id().toString(), anotherCard.id().toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(count("orders")).isOne();
        assertThat(count("order_payments")).isOne();
        assertThat(stock()).isEqualTo(9);

        for (OrderStatus status : List.of(OrderStatus.PREPARING, OrderStatus.DELIVERING, OrderStatus.COMPLETED)) {
            order = orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(status, order.version(), null));
        }
        assertThat(reservationStatus(order)).isEqualTo("CONSUMED");
        assertThat(stock()).isEqualTo(9);
        mvc.perform(get("/api/kitchens/me/orders").with(user(OWNER).roles("KITCHEN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].payment.status").value("PAID"))
                .andExpect(jsonPath("$[0].payment.cardLastFour").doesNotExist())
                .andExpect(jsonPath("$[0].payment.settlement.commissionRate").value(0.10))
                .andExpect(jsonPath("$[0].payment.settlement.commissionAmount").value(75.01))
                .andExpect(jsonPath("$[0].payment.settlement.kitchenAmount").value(675.04));
        assertThat(orders.getMine(CLIENT, order.id()).payment().settlement()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLIENT", "KITCHEN"})
    void cancellingPaidOrderRefundsFullAmountAndReleasesStockOnce(String role) throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        var request = request(dishId, PaymentMethod.ONLINE_TEST);
        var order = create(CLIENT, "online-cancel", request);
        var actor = user(role.equals("CLIENT") ? CLIENT : OWNER).roles(role);
        var cancel = post("/api/orders/" + order.id() + "/cancel").with(actor).with(csrf())
                .contentType("application/json");
        mvc.perform(cancel.content("{\"expectedVersion\":0,\"reason\":\"Приёмочная проверка\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("status").value("CANCELLED"))
                .andExpect(jsonPath("payment.status").value("REFUNDED"))
                .andExpect(jsonPath("payment.refundedAmount").value(100.00));
        mvc.perform(cancel.content("{\"expectedVersion\":0,\"reason\":\"Повтор\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("code").value("ORDER_VERSION_CONFLICT"));

        var replay = create(CLIENT, "online-cancel", request);
        assertThat(replay.id()).isEqualTo(order.id());
        assertThat(replay.payment().status()).isEqualTo(OrderPaymentResponse.Status.REFUNDED);
        assertThat(replay.payment().refundedAt()).isNotNull();
        var settlement = orders.getKitchenOrders(OWNER).getFirst().payment().settlement();
        assertThat(settlement.commissionAmount()).isZero();
        assertThat(settlement.kitchenAmount()).isZero();
        assertThat(count("order_payments")).isOne();
        assertThat(stock()).isEqualTo(10);
        assertThat(reservationStatus(order)).isEqualTo("RELEASED");
        mvc.perform(get("/api/notifications").with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].kind").value(role.equals("CLIENT") ? "CUSTOMER_CANCELLED" : "KITCHEN_CANCELLED"))
                .andExpect(jsonPath("$.items[0].refundedAmount").value(100.00));
        mvc.perform(get("/api/notifications").with(user(OWNER).roles("KITCHEN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(role.equals("CLIENT") ? 2 : 1));
    }

    @Test
    void notificationsArePrivateAndKeepSimulatedChannelSettingsFromTheEvent() throws Exception {
        var client = user(CLIENT).roles("CLIENT");
        var kitchen = user(OWNER).roles("KITCHEN");
        var other = user(OTHER).roles("CLIENT");
        String url = "/api/notifications";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).with(user(ADMIN).roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get(url + "/settings").with(kitchen))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(false));
        mvc.perform(put(url + "/settings").with(kitchen).with(csrf())
                        .contentType("application/json").content("{\"email\":true,\"sms\":false,\"push\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(true));
        mvc.perform(put(url + "/settings").with(client).with(csrf())
                        .contentType("application/json").content("{\"email\":true}"))
                .andExpect(status().isBadRequest());

        var order = checkout(CLIENT, "notifications-first");
        assertThat(create(CLIENT, "notifications-first", request(dishId)).id()).isEqualTo(order.id());
        assertThat(count("order_notifications")).isOne();

        mvc.perform(put(url + "/settings").with(kitchen).with(csrf())
                        .contentType("application/json").content("{\"email\":false,\"sms\":true,\"push\":false}"))
                .andExpect(status().isOk());
        mvc.perform(get(url).with(kitchen)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].orderId").value(order.id().toString()))
                .andExpect(jsonPath("$.items[0].kind").value("NEW_ORDER"))
                .andExpect(jsonPath("$.items[0].simulatedChannels.email").value(true))
                .andExpect(jsonPath("$.items[0].simulatedChannels.sms").value(false))
                .andExpect(jsonPath("$.items[0].simulatedChannels.push").value(true));
        mvc.perform(get(url).with(other)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));

        UUID notification = jdbc.queryForObject("SELECT id FROM order_notifications", UUID.class);
        String markRead = url + "/" + notification + "/read";
        mvc.perform(put(markRead).with(other).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(put(markRead).with(kitchen)).andExpect(status().isForbidden());
        mvc.perform(get(url + "/unread").with(kitchen)).andExpect(jsonPath("$.count").value(1));
        mvc.perform(put(markRead).with(kitchen).with(csrf())).andExpect(status().isNoContent());
        var firstReadAt = jdbc.queryForObject("SELECT read_at::text FROM order_notifications", String.class);
        assertThat(firstReadAt).isNotNull();
        mvc.perform(put(markRead).with(kitchen).with(csrf())).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT read_at::text FROM order_notifications", String.class)).isEqualTo(firstReadAt);
        mvc.perform(get(url + "/unread").with(kitchen)).andExpect(jsonPath("$.count").value(0));

        complete(order);
        mvc.perform(get(url).with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].kind").value(org.hamcrest.Matchers.contains("COMPLETED", "DELIVERING", "ACCEPTED")));
        mvc.perform(get(url).with(kitchen)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void markAllReadIncludesOtherPagesAndOnlyTheCurrentUsersNotifications() throws Exception {
        for (int i = 0; i < 9; i++) {
            complete(checkout(CLIENT, "notifications-bulk-" + i));
        }
        complete(checkout(OTHER, "notifications-bulk-other"));
        var client = user(CLIENT).roles("CLIENT");
        String base = "/api/notifications";

        mvc.perform(get(base + "/unread").with(client)).andExpect(jsonPath("$.count").value(27));
        mvc.perform(get(base).param("page", "1").with(client)).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(put(base + "/read").with(client)).andExpect(status().isForbidden());

        mvc.perform(put(base + "/read").with(client).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(put(base + "/read").with(client).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get(base + "/unread").with(client)).andExpect(jsonPath("$.count").value(0));
        mvc.perform(get(base).param("page", "1").with(client))
                .andExpect(jsonPath("$.items[0].readAt").isNotEmpty())
                .andExpect(jsonPath("$.items[1].readAt").isNotEmpty());
        mvc.perform(get(base + "/unread").with(user(OTHER).roles("CLIENT")))
                .andExpect(jsonPath("$.count").value(3));
        mvc.perform(get(base + "/unread").with(user(OWNER).roles("KITCHEN")))
                .andExpect(jsonPath("$.count").value(10));
    }

    @Test
    void notificationsRollBackWithTheOrderEvenAfterWritingTheirRows() {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            create(CLIENT, "notification-rollback", request(dishId));
            assertThat(count("order_notifications")).isOne();
            status.setRollbackOnly();
        });

        assertThat(count("orders")).isZero();
        assertThat(count("order_notifications")).isZero();
        assertThat(stock()).isEqualTo(10);
        assertThat(carts.get(CLIENT).items()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"UNKNOWN\"", "1"})
    void unsupportedPaymentMethodsDoNotCreateOrders(String paymentMethod) throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        String body = """
                {"deliveryAddress":"Учебная улица, дом 10","phone":"79991234567",
                 "items":[{"dishId":"%s","quantity":1}],"paymentMethod":%s}
                """.formatted(dishId, paymentMethod);
        mvc.perform(post("/api/orders").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .header("Idempotency-Key", "invalid-method").contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("INVALID_REQUEST"));
        assertThat(count("orders")).isZero();
        assertThat(stock()).isEqualTo(10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CASH_ON_DELIVERY", "ONLINE_TEST"})
    void failureAfterReservationRollsBackEveryWrite(PaymentMethod method) {
        OrderCreateRequest checkoutRequest = request(dishId, method);
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        jdbc.execute("""
                CREATE FUNCTION fail_history() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'injected test failure'; END $$
                """);
        jdbc.execute("CREATE TRIGGER fail_history BEFORE INSERT ON order_status_history FOR EACH ROW EXECUTE FUNCTION fail_history()");
        try {
            assertThatThrownBy(() -> create(CLIENT, "rollback-key", checkoutRequest))
                    .isInstanceOf(RuntimeException.class).hasStackTraceContaining("injected test failure");
            assertThat(stock()).isEqualTo(10);
            assertThat(count("orders")).isZero();
            assertThat(count("order_items")).isZero();
            assertThat(count("reservations")).isZero();
            assertThat(count("order_payments")).isZero();
            assertThat(count("order_status_history")).isZero();
            assertThat(carts.get(CLIENT).items()).hasSize(1);
        } finally {
            jdbc.execute("DROP TRIGGER fail_history ON order_status_history");
            jdbc.execute("DROP FUNCTION fail_history()");
        }
        assertThat(create(CLIENT, "rollback-key", checkoutRequest).status()).isEqualTo(OrderStatus.CREATED);
    }

    private String priceQuote(OrderCreateRequest request) {
        ApiException error = catchThrowableOfType(() -> create(CLIENT, "price-key", request), ApiException.class);
        assertThat(error.getCode()).isEqualTo("PRICE_CHANGED");
        return (String) error.getDetails().get("updatedPriceFingerprint");
    }

    @Test
    void priceConfirmationIsBoundToExactQuoteAndOrderKeepsSnapshots() {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        jdbc.update("UPDATE dishes SET price = 125 WHERE id = ?", dishId);
        String oldQuote = priceQuote(request(dishId));
        var confirmed = new OrderCreateRequest(request(dishId).deliveryAddress(), request(dishId).phone(), null,
                request(dishId).items(), true, oldQuote);
        jdbc.update("UPDATE dishes SET price = 140 WHERE id = ?", dishId);
        String newQuote = priceQuote(confirmed);
        assertThat(newQuote).isNotEqualTo(oldQuote);
        assertThat(count("orders")).isZero();
        var order = create(CLIENT, "price-key", new OrderCreateRequest(confirmed.deliveryAddress(), confirmed.phone(),
                null, confirmed.items(), true, newQuote));
        assertThat(order.totalPrice()).isEqualByComparingTo("140.00");
        jdbc.update("UPDATE dishes SET price = 999, name = 'Другое имя', archived = true WHERE id = ?", dishId);
        var saved = orders.getMine(CLIENT, order.id());
        assertThat(saved.items().getFirst().dishName()).isEqualTo("Суп");
        assertThat(saved.totalPrice()).isEqualByComparingTo("140.00");
    }

    @Test
    void acceptingAndCancellingCannotBothSucceed() throws Exception {
        var order = checkout(CLIENT, "cancel-race");
        var results = race(() -> orders.cancelByCustomer(CLIENT, order.id(), order.version()),
                () -> orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(OrderStatus.PREPARING, order.version(), null)));
        assertThat(results.stream().filter(OrderResponse.class::isInstance)).hasSize(1);
        OrderStatus status = orders.getMine(CLIENT, order.id()).status();
        assertThat(status).isIn(OrderStatus.CANCELLED, OrderStatus.PREPARING);
        assertThat(stock()).isEqualTo(status == OrderStatus.CANCELLED ? 10 : 9);
        assertThat(count("order_status_history")).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CASH_ON_DELIVERY", "ONLINE_TEST"})
    void concurrentCancellationsReturnPortionsExactlyOnce(PaymentMethod method) throws Exception {
        var order = checkout(CLIENT, "cancel-twice", method);
        var results = race(() -> orders.cancelByCustomer(CLIENT, order.id(), order.version()),
                () -> orders.cancelByCustomer(CLIENT, order.id(), order.version()));
        assertThat(results.stream().filter(OrderResponse.class::isInstance)).hasSize(1);
        assertThat(results).contains("ORDER_VERSION_CONFLICT");
        assertThat(stock()).isEqualTo(10);
        assertThat(reservationStatus(order)).isEqualTo("RELEASED");
        assertThat(count("order_status_history")).isEqualTo(2);
        if (method == PaymentMethod.ONLINE_TEST) {
            assertThat(orders.getMine(CLIENT, order.id()).payment().status()).isEqualTo(OrderPaymentResponse.Status.REFUNDED);
            assertThat(count("order_payments")).isOne();
        }
    }

    @Test
    void kitchenMustGiveReasonAndCannotSkipStages() {
        var order = checkout(CLIENT, "stages-key");
        conflict("CANCELLATION_REASON_REQUIRED", () -> orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(OrderStatus.CANCELLED, order.version(), " ")));
        conflict("INVALID_ORDER_TRANSITION", () -> orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(OrderStatus.COMPLETED, order.version(), null)));
        orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(OrderStatus.CANCELLED, order.version(), "Нет возможности приготовить"));
        assertThat(stock()).isEqualTo(10);
        assertThat(orders.getMine(CLIENT, order.id()).history().getLast().reason()).isEqualTo("Нет возможности приготовить");
    }

    @Test
    void blockedKitchenCannotSellButCanCompleteExistingOrder() {
        var order = checkout(CLIENT, "blocked-key");
        carts.add(OTHER, new CartItemRequest(dishId, 1, false));
        moderation.block(kitchenId, ADMIN, "Проверка кухни");
        conflict("KITCHEN_CLOSED", () -> create(OTHER, "blocked-new", request(dishId)));
        conflict("KITCHEN_CLOSED", () -> carts.add(CLIENT, new CartItemRequest(dishId, 1, false)));
        assertThat(kitchens.getMine(OWNER).acceptingOrders()).isFalse();
        complete(order);
        assertThat(orders.getMine(CLIENT, order.id()).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(stock()).isEqualTo(9);
    }

    private void complete(OrderResponse order) {
        for (OrderStatus status : List.of(OrderStatus.PREPARING, OrderStatus.DELIVERING, OrderStatus.COMPLETED)) {
            order = orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(status, order.version(), null));
        }
    }

    @Test
    void orderDetailsExposeCatalogPhotoForArchivedDishReview() throws Exception {
        var order = checkout(CLIENT, "review-item-photo");
        complete(order);
        assertThat(orders.getMine(CLIENT, order.id()).items().getFirst().photoUrl()).isNull();

        String photoUrl = "https://example.test/ordered-dish.jpg";
        jdbc.update("UPDATE dishes SET photo_url = ?, archived = true WHERE id = ?", photoUrl, dishId);
        mvc.perform(get("/api/orders/" + order.id()).with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].photoUrl").value(photoUrl));
        mvc.perform(get("/api/orders/" + order.id()).with(user(OTHER).roles("CLIENT")))
                .andExpect(status().isNotFound());
    }

    @Test
    void excludedIngredientsWarnButKeepCartAndAllowOrders() {
        jdbc.update("UPDATE dishes SET photo_url = ? WHERE id = ?", "https://example.test/dish.jpg", dishId);
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        preferences.update(CLIENT, new PreferenceRequest(Set.of(), Set.of(), Set.of(ingredientId), null, null));
        var item = carts.get(CLIENT).items().getFirst();
        assertThat(item.photoUrl()).isEqualTo("https://example.test/dish.jpg");
        assertThat(item.excludedIngredients()).hasSize(1);
        assertThat(item.available()).isTrue();
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        carts.updateQuantity(CLIENT, dishId, 1);
        assertThat(recommendations.checkCompatibility(CLIENT, dishId).compatible()).isFalse();
        assertThat(recommendations.recommend(CLIENT, 0, 20).content()).isEmpty();
        preferences.update(CLIENT, new PreferenceRequest(Set.of(), Set.of(), Set.of(), null, null));
        assertThat(carts.get(CLIENT).items().getFirst().excludedIngredients()).isEmpty();
        preferences.update(CLIENT, new PreferenceRequest(Set.of(), Set.of(), Set.of(ingredientId), null, null));
        int previousStock = stock();
        var order = create(CLIENT, "excluded-key", request(dishId));
        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(stock()).isEqualTo(previousStock - 1);
        assertThat(reservationStatus(order)).isEqualTo("ACTIVE");
    }

    @Test
    void preferenceChangeKeepsConcurrentlyAddedItemsAndUpdatesWarnings() throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<PreferenceResponse> pending = transaction(() -> {
                jdbc.queryForObject("SELECT id FROM carts WHERE user_id = ? FOR UPDATE", UUID.class, clientId);
                Future<PreferenceResponse> future = executor.submit(() -> preferences.update(CLIENT,
                        new PreferenceRequest(Set.of(), Set.of(), Set.of(ingredientId), null, null)));
                await().atMost(Duration.ofSeconds(5)).until(future::isDone);
                carts.add(CLIENT, new CartItemRequest(otherDishId, 1, false));
                return future;
            });
            pending.get(20, TimeUnit.SECONDS);
            assertThat(carts.get(CLIENT).items()).hasSize(2)
                    .allSatisfy(item -> assertThat(item.excludedIngredients()).hasSize(1));
        }
    }

    @Test
    void reviewsRequireCompletedOwnedOrderAndModerationUpdatesAggregates() {
        var order = checkout(CLIENT, "review-key");
        var request = new OrderReviewRequest(List.of(new ReviewItemRequest(order.items().getFirst().id(), 5, true, "Вкусно")));
        conflict("ORDER_NOT_COMPLETED", () -> reviews.create(CLIENT, order.id(), request));
        complete(order);
        conflict("ORDER_NOT_FOUND", () -> reviews.create(OTHER, order.id(), request));
        var review = reviews.create(CLIENT, order.id(), request).getFirst();
        conflict("REVIEW_ALREADY_EXISTS", () -> reviews.create(CLIENT, order.id(), request));
        assertThat(review.status()).isEqualTo(ReviewStatus.VISIBLE);
        assertThat(reviewQueries.summary(dishId).averageRating()).isEqualTo(5.0);
        assertThat(reviewQueries.summary(dishId).repeatOrderPercent()).isEqualTo(100);
        conflict("MODERATION_REASON_REQUIRED", () -> reviews.hide(ADMIN, review.id(), " "));
        assertThat(reviews.hide(ADMIN, review.id(), "Нарушение правил").status()).isEqualTo(ReviewStatus.HIDDEN);
        assertThat(reviewQueries.summary(dishId).reviewCount()).isZero();
        assertThat(reviewQueries.summary(dishId).averageRating()).isNull();
        assertThat(reviewQueries.summary(dishId).repeatOrderPercent()).isNull();
        assertThat(reviews.findVisibleByDish(dishId)).isEmpty();
        assertThat(reviews.findForAdmin(false)).hasSize(1);
    }

    @Test
    void protectedEndpointsRequireAuthenticationRolesAndOwnership() throws Exception {
        var order = checkout(CLIENT, "security-key");
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("code").value("AUTHENTICATION_REQUIRED")).andExpect(jsonPath("message").isString());
        mvc.perform(get("/api/orders/" + order.id()).with(user(OTHER).roles("CLIENT"))).andExpect(status().isNotFound());
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(user(OTHER).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/reviews").with(user(CLIENT).roles("CLIENT"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("code").value("ACCESS_DENIED"));
        mvc.perform(get("/api/kitchens/me/orders").with(user(CLIENT).roles("CLIENT"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/orders").with(user(OWNER).roles("KITCHEN"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(user(CLIENT).roles("CLIENT")).with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/dishes/" + dishId)).andExpect(status().isOk())
                .andExpect(jsonPath("deliveryAddress").doesNotExist()).andExpect(jsonPath("phone").doesNotExist());
    }

    @Test
    void anotherKitchenCannotChangeOrderOrDish() throws Exception {
        UUID stranger = insertUser("stranger@example.test", "KITCHEN");
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status, accepting_orders, created_at)
                VALUES (?, ?, 'Другая', 'Описание', 'Контакты', 'Район', 'APPROVED', true, now())
                """, UUID.randomUUID(), stranger);
        var order = checkout(CLIENT, "ownership-key");
        mvc.perform(patch("/api/kitchens/me/orders/" + order.id() + "/status")
                        .with(user("stranger@example.test").roles("KITCHEN")).with(csrf())
                        .contentType("application/json").content("{\"status\":\"PREPARING\",\"expectedVersion\":0}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/kitchens/me/dishes/" + dishId)
                        .with(user("stranger@example.test").roles("KITCHEN")).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(orders.getMine(CLIENT, order.id()).status()).isEqualTo(OrderStatus.CREATED);
    }

    private String csrfToken(MockHttpSession session) throws Exception {
        String json = mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(json, "$.token");
    }

    @Test
    void clientCanSetAndClearOptionalProfileNames() throws Exception {
        var client = user(CLIENT).roles("CLIENT");
        String path = "/api/auth/me/profile";

        mvc.perform(put(path).with(client).with(csrf()).contentType("application/json")
                        .content("""
                                {"firstName":"  Анна ", "lastName":" Тестова-Иванова  "}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(CLIENT))
                .andExpect(jsonPath("$.firstName").value("Анна"))
                .andExpect(jsonPath("$.lastName").value("Тестова-Иванова"));
        mvc.perform(get("/api/auth/me").with(client)).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Анна"))
                .andExpect(jsonPath("$.lastName").value("Тестова-Иванова"));
        mvc.perform(get("/api/auth/me").with(user(OTHER).roles("CLIENT"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.lastName").value(org.hamcrest.Matchers.nullValue()));

        mvc.perform(put(path).with(client).with(csrf()).contentType("application/json")
                        .content("{\"firstName\":\"  \", \"lastName\":\"Тестова\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.lastName").value("Тестова"));
        mvc.perform(put(path).with(client).with(csrf()).contentType("application/json").content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.lastName").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void savedDeliveryContactsAreValidatedAndScopedToTheClientProfile() throws Exception {
        String path = "/api/auth/me/delivery";
        String contacts = """
                {"deliveryAddress":"  Санкт-Петербург, улица Пушкина, 10  ","phone":" +7 (999) 123-45-67 "}
                """;
        mvc.perform(put(path).with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content(contacts))
                .andExpect(status().isOk())
                .andExpect(jsonPath("deliveryAddress").value("Санкт-Петербург, улица Пушкина, 10"))
                .andExpect(jsonPath("phone").value("+7 (999) 123-45-67"));

        mvc.perform(put(path).with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"deliveryAddress\":\"коротко\",\"phone\":\"1111111111\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("fields.deliveryAddress").exists());
        mvc.perform(put(path).with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"phone\":\"1111111111\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("fields.phone").exists());
        mvc.perform(put(path).with(user(OWNER).roles("KITCHEN")).with(csrf())
                        .contentType("application/json").content(contacts))
                .andExpect(status().isForbidden());

        mvc.perform(put("/api/auth/me/profile").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"firstName\":\"Анна\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("phone").value("+7 (999) 123-45-67"));
        mvc.perform(get("/api/auth/me").with(user(OTHER).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("deliveryAddress").doesNotExist());
        mvc.perform(put(path).with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"deliveryAddress\":\"\",\"phone\":\"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("phone").doesNotExist())
                .andExpect(jsonPath("deliveryAddress").doesNotExist()).andExpect(jsonPath("firstName").value("Анна"));
    }

    @Test
    void profileUpdateRequiresClientAndValidInput() throws Exception {
        String path = "/api/auth/me/profile";
        mvc.perform(put(path).with(user(CLIENT).roles("CLIENT")).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(user(OWNER).roles("KITCHEN")).with(csrf())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(user(OWNER).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).with(user(CLIENT).roles("CLIENT")).with(csrf()).contentType("application/json")
                        .content("{\"lastName\":\"" + "а".repeat(81) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.lastName").exists());
    }

    @Test
    void realLoginRotatesCsrfAndLogoutInvalidatesSessionButKeepsCart() throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        var session = new MockHttpSession();
        String oldToken = csrfToken(session);
        mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", oldToken)
                        .contentType("application/x-www-form-urlencoded")
                        .param("email", CLIENT).param("password", PASSWORD))
                .andExpect(status().isNoContent());
        String newToken = csrfToken(session);
        mvc.perform(delete("/api/cart").session(session).header("X-CSRF-TOKEN", oldToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("code").value("ACCESS_DENIED"))
                .andExpect(header().exists("X-Request-ID"));
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("email").value(CLIENT));
        mvc.perform(post("/api/auth/logout").session(session).header("X-CSRF-TOKEN", newToken)).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        session = new MockHttpSession();
        mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN", csrfToken(session))
                .param("email", CLIENT).param("password", PASSWORD)).andExpect(status().isNoContent());
        mvc.perform(get("/api/cart").session(session)).andExpect(status().isOk()).andExpect(jsonPath("items.length()").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "{\"quantity\":0}", "{\"dishId\":null,\"quantity\":1}"})
    void malformedCartRequestsReturn400(String json) throws Exception {
        mvc.perform(post("/api/cart/items").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content(json))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").exists());
        assertThat(count("cart_items")).isZero();
    }

    @Test
    void fullHttpOrderLifecycleWithOptionalFlagsOmitted() throws Exception {
        mvc.perform(post("/api/cart/items").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"dishId\":\"" + dishId + "\",\"quantity\":1}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("items.length()").value(1));
        String body = """
                {"deliveryAddress":"Санкт-Петербург, Тестовая 10", "phone":"79991234567",
                 "items":[{"dishId":"%s","quantity":1}]}
                """.formatted(dishId);
        var created = mvc.perform(post("/api/orders").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .header("Idempotency-Key", "http-lifecycle").contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("totalPrice").value(100))
                .andExpect(jsonPath("status").value("CREATED")).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(created, "$.id");
        String itemId = com.jayway.jsonpath.JsonPath.read(created, "$.items[0].id");
        mvc.perform(post("/api/orders").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .header("Idempotency-Key", "http-lifecycle").contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("id").value(id));
        long version = 0;
        for (String next : List.of("PREPARING", "DELIVERING", "COMPLETED")) {
            mvc.perform(patch("/api/kitchens/me/orders/" + id + "/status").with(user(OWNER).roles("KITCHEN")).with(csrf())
                            .contentType("application/json").content("{\"status\":\"" + next + "\",\"expectedVersion\":" + version + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("status").value(next))
                    .andExpect(jsonPath("version").value(++version));
        }
        mvc.perform(post("/api/orders/" + id + "/reviews").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("""
                                {"items":[{"orderItemId":"%s","rating":5,"reordered":true,"text":"Вкусно"}]}
                                """.formatted(itemId)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].rating").value(5));
        mvc.perform(get("/api/dishes/" + dishId + "/reviews")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/orders/" + id).with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("history.length()").value(4));
        assertThat(stock()).isEqualTo(9);
    }

    @Test
    void registrationCannotGrantAdminAndEmailIsNormalized() throws Exception {
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content("""
                {"email":" New@Example.Test ","password":"test-password-123","role":"ADMIN"}
                """))
                .andExpect(status().isCreated()).andExpect(jsonPath("role").value("CLIENT"))
                .andExpect(jsonPath("email").value("new@example.test")).andExpect(jsonPath("passwordHash").doesNotExist());
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email_normalized = 'new@example.test'", String.class);
        assertThat(hash).isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content("""
                {"email":"new@example.test","password":"test-password-123"}
                """)).andExpect(status().isConflict());
    }

    @Test
    void kitchenApplicationApprovalAndDishManagementWorkWithoutSql() throws Exception {
        String json = mvc.perform(post("/api/kitchens").with(user(OTHER).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("""
                                {"name":"Новая кухня","description":"Домашние блюда","contacts":"79991234567","deliveryArea":"Центр","pickupAddress":"Учебная улица, дом 1"}
                                """))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = com.jayway.jsonpath.JsonPath.read(json, "$.id");
        var admin = user(ADMIN).roles("ADMIN");
        String approve = "/api/admin/kitchens/" + id + "/approve";
        mvc.perform(post(approve).with(admin).with(csrf()).contentType("application/json")
                        .content("{\"kitchenDetailsVerified\":true,\"contactsVerified\":false,\"deliveryAreaVerified\":true}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("KITCHEN_CHECKLIST_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email_normalized = ?", String.class, OTHER)).isEqualTo("CLIENT");
        mvc.perform(post(approve).with(admin).with(csrf()).contentType("application/json")
                        .content("""
                                {"kitchenDetailsVerified":true,"contactsVerified":true,"deliveryAreaVerified":true,
                                 "legacyPickupAddress":"Другой адрес, дом 9"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("status").value("APPROVED"))
                .andExpect(jsonPath("pickupAddress").value("Учебная улица, дом 1"))
                .andExpect(jsonPath("verifiedAt").isNotEmpty());
        mvc.perform(get("/api/admin/kitchens").param("status", "APPROVED").with(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == '%s')].verifiedBy".formatted(id))
                        .value(org.hamcrest.Matchers.contains(jdbc.queryForObject(
                                "SELECT id::text FROM users WHERE email_normalized = ?", String.class, ADMIN))));
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE email_normalized = ?", String.class, OTHER)).isEqualTo("KITCHEN");
        var owner = user(OTHER).roles("KITCHEN");
        mvc.perform(patch("/api/kitchens/me/availability").with(owner).with(csrf())
                .contentType("application/json").content("{\"acceptingOrders\":true}")).andExpect(status().isOk());
        String dishJson = """
                {"name":"Каша","description":"Сытный завтрак","categoryId":"%s","ingredientIds":["%s"],
                 "price":120.50,"weightGrams":200,"kcalPerPortion":200,"availablePortions":3}
                """.formatted(categoryId, ingredientId);
        String dish = mvc.perform(post("/api/kitchens/me/dishes").with(owner).with(csrf())
                        .contentType("application/json").content(dishJson)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String createdId = com.jayway.jsonpath.JsonPath.read(dish, "$.id");
        mvc.perform(put("/api/kitchens/me/dishes/" + createdId).with(owner).with(csrf())
                .contentType("application/json").content(dishJson.replace("120.50", "150.00")))
                .andExpect(status().isOk()).andExpect(jsonPath("price").value(150));
        mvc.perform(delete("/api/kitchens/me/dishes/" + createdId).with(owner).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/dishes/" + createdId)).andExpect(status().isNotFound());
    }

    @Test
    void checksAddressForNewAndLegacyKitchenApplications() throws Exception {
        mvc.perform(post("/api/kitchens").with(user(OTHER).roles("CLIENT")).with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"name":"Кухня","description":"Домашние блюда","contacts":"79991234567","deliveryArea":"Центр"}
                                """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.pickupAddress").exists());

        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status, accepting_orders, created_at)
                SELECT ?, id, 'Старая заявка', 'Описание', 'legacy@example.test', 'Район', 'PENDING', false, now()
                FROM users WHERE email_normalized = ?
                """, id, OTHER);
        var approval = post("/api/admin/kitchens/" + id + "/approve").with(user(ADMIN).roles("ADMIN")).with(csrf())
                .contentType("application/json");
        mvc.perform(approval.content("""
                        {"kitchenDetailsVerified":true,"contactsVerified":true,"deliveryAreaVerified":true}
                        """))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("KITCHEN_ADDRESS_REQUIRED"));
        mvc.perform(approval.content("""
                        {"kitchenDetailsVerified":true,"contactsVerified":true,"deliveryAreaVerified":true,
                         "legacyPickupAddress":"Учебный переулок, дом 5"}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("pickupAddress").value("Учебный переулок, дом 5"));
    }

    @Test
    void demoDeliveryPersistsAcrossReadsAndIsPrivate() throws Exception {
        var order = checkout(CLIENT, "delivery-demo");
        var preparing = orders.changeStatusByKitchen(OWNER, order.id(),
                new OrderStatusRequest(OrderStatus.PREPARING, order.version(), null));
        assertThat(preparing.delivery()).isNull();

        var started = orders.changeStatusByKitchen(OWNER, order.id(),
                new OrderStatusRequest(OrderStatus.DELIVERING, preparing.version(), null));
        var delivery = started.delivery();
        assertThat(delivery.routeId()).isEqualTo("DISTRICT_V1");
        assertThat(delivery.durationSeconds()).isEqualTo(50);
        assertThat(delivery.route()).hasSize(7);
        var attempt = new OrderStatusRequest(OrderStatus.DELIVERING, preparing.version(), null);
        conflict("ORDER_VERSION_CONFLICT", () -> orders.changeStatusByKitchen(OWNER, order.id(), attempt));
        assertThat(orders.getMine(CLIENT, order.id()).delivery()).isEqualTo(delivery);
        assertThat(orders.getKitchenOrders(OWNER).getFirst().delivery()).isEqualTo(delivery);

        mvc.perform(get("/api/orders/" + order.id()).with(user(OTHER).roles("CLIENT")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/orders/" + order.id()).with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.delivery.routeId").value("DISTRICT_V1"))
                .andExpect(jsonPath("$.delivery.route.length()").value(7));
        var completed = orders.changeStatusByKitchen(OWNER, order.id(),
                new OrderStatusRequest(OrderStatus.COMPLETED, started.version(), null));
        assertThat(completed.delivery()).isEqualTo(delivery);
        assertThat(reservationStatus(order)).isEqualTo("CONSUMED");
    }

    @Test
    void unavailableDeliveryStorageRollsBackDispatchAndAllowsRetry() {
        var order = checkout(CLIENT, "delivery-retry");
        var preparing = orders.changeStatusByKitchen(OWNER, order.id(),
                new OrderStatusRequest(OrderStatus.PREPARING, order.version(), null));
        var dispatch = new OrderStatusRequest(OrderStatus.DELIVERING, preparing.version(), null);
        jdbc.execute("ALTER TABLE orders ADD CONSTRAINT test_unavailable_delivery CHECK (delivery_started_at IS NULL)");
        try {
            assertThatThrownBy(() -> orders.changeStatusByKitchen(OWNER, order.id(), dispatch))
                    .isInstanceOf(RuntimeException.class).hasStackTraceContaining("test_unavailable_delivery");
            var unchanged = orders.getMine(CLIENT, order.id());
            assertThat(unchanged.status()).isEqualTo(OrderStatus.PREPARING);
            assertThat(unchanged.version()).isEqualTo(preparing.version());
            assertThat(unchanged.delivery()).isNull();
            assertThat(unchanged.history()).hasSize(2);
            assertThat(reservationStatus(order)).isEqualTo("ACTIVE");
            assertThat(count("order_notifications")).isEqualTo(2);
        } finally {
            jdbc.execute("ALTER TABLE orders DROP CONSTRAINT test_unavailable_delivery");
        }
        assertThat(orders.changeStatusByKitchen(OWNER, order.id(), dispatch).delivery()).isNotNull();
    }

    @Test
    void replacementRequiresConfirmationAndFailedReplacementPreservesCart() {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        UUID secondOwner = insertUser("second@example.test", "KITCHEN");
        UUID secondKitchen = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status, accepting_orders, created_at)
                VALUES (?, ?, 'Другая', 'Описание', 'Контакты', 'Район', 'APPROVED', true, now())
                """, secondKitchen, secondOwner);
        jdbc.update("UPDATE dishes SET kitchen_id = ? WHERE id = ?", secondKitchen, otherDishId);
        conflict("CART_KITCHEN_MISMATCH", () -> carts.add(CLIENT, new CartItemRequest(otherDishId, 1, false)));
        assertThat(carts.get(CLIENT).items().getFirst().dishId()).isEqualTo(dishId);
        carts.add(CLIENT, new CartItemRequest(otherDishId, 1, true));
        assertThat(carts.get(CLIENT).items()).singleElement().satisfies(item -> assertThat(item.dishId()).isEqualTo(otherDishId));
        assertThat(carts.get(CLIENT).kitchenId()).isEqualTo(secondKitchen);
        assertThat(stock()).isEqualTo(10);
    }

    @Test
    void cartQuantityAndDistinctItemLimitsAreEnforced() {
        jdbc.update("UPDATE dishes SET available_portions = 200 WHERE id = ?", dishId);
        carts.add(CLIENT, new CartItemRequest(dishId, 99, false));
        conflict("CART_QUANTITY_LIMIT", () -> carts.add(CLIENT, new CartItemRequest(dishId, 1, false)));
        for (int i = 0; i < 29; i++) carts.add(CLIENT, new CartItemRequest(dish(1), 1, false));
        conflict("CART_ITEMS_LIMIT", () -> carts.add(CLIENT, new CartItemRequest(otherDishId, 1, false)));
        assertThat(carts.get(CLIENT).items()).hasSize(30);
    }

    @Test
    void preferencesValidateConflictsAndRecommendationsExplainScores() {
        conflict("PREFERENCE_INGREDIENT_CONFLICT", () -> preferences.update(CLIENT,
                new PreferenceRequest(Set.of(), Set.of(ingredientId), Set.of(ingredientId), null, null)));
        conflict("INVALID_KCAL_RANGE", () -> preferences.update(CLIENT,
                new PreferenceRequest(Set.of(), Set.of(), Set.of(), 500, 100)));
        preferences.update(CLIENT, new PreferenceRequest(Set.of(categoryId), Set.of(ingredientId), Set.of(), 200, 300));
        var result = recommendations.recommend(CLIENT, 0, 20);
        assertThat(result.scoringEnabled()).isTrue();
        assertThat(result.content()).allSatisfy(item -> {
            assertThat(item.score()).isEqualTo(100);
            assertThat(item.explanation()).hasSize(3);
        });
        assertThat(result.content().stream().map(item -> item.dish().id()).toList()).isSorted();
        assertThat(recommendations.recommend(CLIENT, Integer.MAX_VALUE, 100).content()).isEmpty();
    }

    @Test
    void orderHistoryRecommendationsUseOnlyThisClientsCompletedOrders() throws Exception {
        UUID otherCategory = jdbc.queryForObject("SELECT id FROM categories WHERE id <> ? LIMIT 1", UUID.class, categoryId);
        UUID foreignDish = dish(5);
        UUID pendingDish = dish(5);
        UUID cancelledDish = dish(5);
        jdbc.update("UPDATE dishes SET category_id = ? WHERE id IN (?, ?, ?)",
                otherCategory, foreignDish, pendingDish, cancelledDish);

        carts.add(OTHER, new CartItemRequest(foreignDish, 1, false));
        complete(create(OTHER, "history-other-client", request(foreignDish)));
        carts.add(CLIENT, new CartItemRequest(pendingDish, 1, false));
        create(CLIENT, "history-active-order", request(pendingDish));
        carts.add(CLIENT, new CartItemRequest(cancelledDish, 1, false));
        var cancelled = create(CLIENT, "history-cancelled-order", request(cancelledDish));
        orders.cancelByCustomer(CLIENT, cancelled.id(), cancelled.version());

        String path = "/api/recommendations/order-history";
        mvc.perform(get(path).with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).with(user(OWNER).roles("KITCHEN"))).andExpect(status().isForbidden());

        complete(checkout(CLIENT, "history-completed-order"));
        mvc.perform(get(path).with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].dish.id").value(dishId.toString()))
                .andExpect(jsonPath("$[0].reason").value("ORDERED_BEFORE"))
                .andExpect(jsonPath("$[1].dish.id").value(otherDishId.toString()))
                .andExpect(jsonPath("$[1].reason").value("SIMILAR_CATEGORY"));
    }

    @Test
    void orderHistoryRecommendationsCombineCurrentPreferencesWithFrequencyAndAvailability() {
        UUID frequentDish = dish(8);
        UUID lessFrequentDish = dish(8);
        UUID lowerMatch = dish(8);
        UUID excluded = dish(8);
        UUID archived = dish(8);
        UUID soldOut = dish(0);
        UUID closedDish = dish(8);
        UUID closedOwner = insertUser("history-closed@example.test", "KITCHEN");
        UUID closedKitchen = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status, accepting_orders, created_at)
                VALUES (?, ?, 'Закрытая', '', '', '', 'APPROVED', false, now())
                """, closedKitchen, closedOwner);
        jdbc.update("UPDATE dishes SET kitchen_id = ? WHERE id = ?", closedKitchen, closedDish);
        jdbc.update("UPDATE dishes SET price = 140 WHERE id = ?", otherDishId);
        jdbc.update("UPDATE dishes SET price = 20, kcal_per_portion = 700 WHERE id IN (?, ?)", lessFrequentDish, lowerMatch);
        jdbc.update("UPDATE dishes SET kcal_per_portion = 700 WHERE id = ?", frequentDish);
        jdbc.update("UPDATE dishes SET price = 10 WHERE id IN (?, ?, ?, ?)", excluded, archived, soldOut, closedDish);
        jdbc.update("UPDATE dishes SET archived = true WHERE id = ?", archived);
        UUID excludedIngredient = jdbc.queryForObject("SELECT id FROM ingredients WHERE id <> ? LIMIT 1", UUID.class, ingredientId);
        jdbc.update("INSERT INTO dish_ingredients VALUES (?, ?)", excluded, excludedIngredient);

        complete(checkout(CLIENT, "history-high-profile-match"));
        for (String key : List.of("history-frequent-first", "history-frequent-second")) {
            carts.add(CLIENT, new CartItemRequest(frequentDish, 1, false));
            complete(create(CLIENT, key, request(frequentDish)));
        }
        carts.add(CLIENT, new CartItemRequest(lessFrequentDish, 1, false));
        complete(create(CLIENT, "history-less-frequent", request(lessFrequentDish)));
        assertThat(recommendations.recommendFromOrderHistory(CLIENT)).extracting(item -> item.dish().id())
                .startsWith(frequentDish, lessFrequentDish);

        preferences.update(CLIENT, new PreferenceRequest(Set.of(), Set.of(), Set.of(excludedIngredient), 200, 300));
        var matches = recommendations.recommendFromOrderHistory(CLIENT);
        assertThat(matches).extracting(item -> item.dish().id())
                .containsExactly(dishId, frequentDish, otherDishId, lowerMatch);
        assertThat(matches).extracting(OrderHistoryRecommendation::score).containsExactly(100, 0, 100, 0);
    }

    @Test
    void mealPlanKeepsBudgetAndUsesPreferencesWithoutUnavailableDishes() {
        UUID affordable = dish(1);
        UUID unaffordableFavorite = dish(1);
        UUID excluded = dish(1);
        UUID soldOut = dish(0);
        UUID archived = dish(1);
        UUID kitchenClosedDish = dish(1);
        UUID closedOwner = insertUser("closed@example.test", "KITCHEN");
        UUID closedKitchen = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status, accepting_orders, created_at)
                VALUES (?, ?, 'Закрытая', '', '', '', 'APPROVED', false, now())
                """, closedKitchen, closedOwner);
        UUID excludedIngredient = jdbc.queryForObject("SELECT id FROM ingredients WHERE id <> ? LIMIT 1", UUID.class, ingredientId);
        jdbc.update("INSERT INTO dish_ingredients VALUES (?, ?)", excluded, excludedIngredient);
        jdbc.update("UPDATE dishes SET price = 180.25 WHERE id = ?", dishId);
        jdbc.update("UPDATE dishes SET kcal_per_portion = 700, price = 90.75 WHERE id = ?", affordable);
        jdbc.update("UPDATE dishes SET kcal_per_portion = 700 WHERE id = ?", otherDishId);
        jdbc.update("UPDATE dishes SET price = 185 WHERE id = ?", unaffordableFavorite);
        jdbc.update("UPDATE dishes SET price = 20 WHERE id IN (?, ?, ?, ?)", excluded, soldOut, archived, kitchenClosedDish);
        jdbc.update("UPDATE dishes SET archived = true WHERE id = ?", archived);
        jdbc.update("UPDATE dishes SET kitchen_id = ? WHERE id = ?", closedKitchen, kitchenClosedDish);
        preferences.update(CLIENT, new PreferenceRequest(Set.of(), Set.of(), Set.of(excludedIngredient), 200, 300));

        var plan = mealPlans.generate(CLIENT, new BigDecimal("371.00"));

        assertThat(plan.slots()).hasSize(9);
        assertThat(filledMeals(plan)).extracting(item -> item.dish().id())
                .containsExactlyInAnyOrder(dishId, affordable, otherDishId);
        assertThat(filledMeals(plan)).filteredOn(item -> item.dish().id().equals(dishId))
                .singleElement().satisfies(item -> assertThat(item.score()).isEqualTo(100));
        assertThat(plan.total()).isEqualByComparingTo("371.00");
        assertThat(plan.remaining()).isEqualByComparingTo("0.00");
        assertThat(count("cart_items")).isZero();
        assertThat(stock()).isEqualTo(10);
    }

    @Test
    void mealPlanRepeatsOnlyWithinStockWhenThreeDistinctDishesDoNotFit() {
        jdbc.update("UPDATE dishes SET price = 100.33, available_portions = 3 WHERE id = ?", dishId);
        jdbc.update("UPDATE dishes SET price = 250 WHERE id = ?", otherDishId);

        var plan = mealPlans.generate(CLIENT, new BigDecimal("301.00"));
        assertThat(filledMeals(plan)).extracting(item -> item.dish().id()).containsExactly(dishId, dishId, dishId);
        assertThat(plan.remaining()).isEqualByComparingTo("0.01");
        assertThat(filledMeals(mealPlans.generate(CLIENT, new BigDecimal("300.98")))).hasSize(2);
        jdbc.update("UPDATE dishes SET available_portions = 2 WHERE id = ?", dishId);
        assertThat(filledMeals(mealPlans.generate(CLIENT, new BigDecimal("301.00")))).hasSize(2);
        conflict("MEAL_PLAN_UNAVAILABLE", () -> mealPlans.generate(CLIENT, new BigDecimal("100.32")));
    }

    @Test
    void mealPlanFillsAllMealsOrMaximizesTheirCountWithinBudget() {
        UUID breakfast = dish(3);
        UUID dinner = dish(3);
        jdbc.update("UPDATE dishes SET category_id = (SELECT id FROM categories WHERE name = 'Завтраки'), price = 90 WHERE id = ?", breakfast);
        jdbc.update("UPDATE dishes SET category_id = (SELECT id FROM categories WHERE name = 'Горячие блюда'), price = 110 WHERE id = ?", dinner);
        jdbc.update("UPDATE dishes SET available_portions = 3 WHERE id = ?", dishId);
        jdbc.update("UPDATE dishes SET archived = true WHERE id = ?", otherDishId);

        var full = mealPlans.generate(CLIENT, new BigDecimal("900.00"));
        assertThat(full.slots()).hasSize(9).allSatisfy(slot -> {
            UUID expected = switch (slot.meal()) {
                case BREAKFAST -> breakfast;
                case LUNCH -> dishId;
                case DINNER -> dinner;
            };
            assertThat(slot.item().dish().id()).isEqualTo(expected);
        });
        assertThat(full.total()).isEqualByComparingTo("900.00");
        var partial = mealPlans.generate(CLIENT, new BigDecimal("800.00"));
        assertThat(filledMeals(partial)).hasSize(8);
        assertThat(partial.total()).isLessThanOrEqualTo(new BigDecimal("800.00"));
    }

    private static List<RecommendationDishResponse> filledMeals(MealPlanService.Plan plan) {
        return plan.slots().stream().map(MealPlanService.MealSlot::item).filter(Objects::nonNull).toList();
    }

    @Test
    void mealPlanReplacementKeepsOtherDaysAndRechecksBudgetAndStock() {
        UUID third = dish(1);
        UUID replacement = dish(1);
        UUID tooExpensive = dish(1);
        jdbc.update("UPDATE dishes SET price = 130 WHERE id = ?", otherDishId);
        jdbc.update("UPDATE dishes SET price = 110 WHERE id = ?", third);
        jdbc.update("UPDATE dishes SET price = 105.75 WHERE id = ?", replacement);
        jdbc.update("UPDATE dishes SET price = 145 WHERE id = ?", tooExpensive);
        jdbc.update("UPDATE dishes SET available_portions = 1 WHERE id = ?", dishId);
        UUID breakfast = dish(1);
        jdbc.update("UPDATE dishes SET category_id = (SELECT id FROM categories WHERE name = 'Завтраки'), price = 20 WHERE id = ?", breakfast);
        var request = new MealPlanService.AlternativesRequest(new BigDecimal("350"),
                Arrays.asList(null, dishId, null, null, otherDishId, null, null, third, null), 5);

        var options = mealPlans.alternatives(CLIENT, request);
        assertThat(options).singleElement().satisfies(option -> {
            assertThat(filledMeals(option)).extracting(item -> item.dish().id()).containsExactly(dishId, replacement, third);
            assertThat(option.slots().get(4).meal()).isEqualTo(MealPlanService.Meal.LUNCH);
            assertThat(option.total()).isEqualByComparingTo("315.75");
            assertThat(option.remaining()).isEqualByComparingTo("34.25");
        });
        jdbc.update("UPDATE dishes SET available_portions = 0 WHERE id = ?", replacement);
        assertThat(mealPlans.alternatives(CLIENT, request)).isEmpty();
        jdbc.update("UPDATE dishes SET available_portions = 0 WHERE id = ?", dishId);
        conflict("MEAL_PLAN_STALE", () -> mealPlans.alternatives(CLIENT, request));
    }

    @Test
    void mealPlanHttpValidatesBudgetAndRequiresClientRole() throws Exception {
        String path = "/api/recommendations/meal-plan";
        mvc.perform(post(path).with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"budget\":300.00}"))
                .andExpect(status().isOk()).andExpect(jsonPath("slots.length()").value(9))
                .andExpect(jsonPath("slots[0].meal").value("BREAKFAST"))
                .andExpect(jsonPath("slots[1].meal").value("LUNCH"))
                .andExpect(jsonPath("remaining").value(0));
        mvc.perform(post(path).with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("{\"budget\":300.001}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("fields.budget").exists());
        mvc.perform(post(path).with(user(OWNER).roles("KITCHEN")).with(csrf())
                        .contentType("application/json").content("{\"budget\":300}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void cartBatchAddsPortionsInOneRequestAndPreservesCurrentCartOnStockFailure() throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        String request = """
                {"items":[{"dishId":"%s","quantity":2,"expectedUnitPrice":100},
                          {"dishId":"%s","quantity":1,"expectedUnitPrice":100}]}
                """.formatted(dishId, otherDishId);
        mvc.perform(post("/api/cart/items/batch").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content(request))
                .andExpect(status().isCreated()).andExpect(jsonPath("items.length()").value(2))
                .andExpect(jsonPath("totalPrice").value(400));
        assertThat(carts.get(CLIENT).items()).filteredOn(item -> item.dishId().equals(dishId))
                .singleElement().satisfies(item -> assertThat(item.quantity()).isEqualTo(3));

        UUID last = dishId.compareTo(otherDishId) > 0 ? dishId : otherDishId;
        jdbc.update("UPDATE dishes SET available_portions = 0 WHERE id = ?", last);
        var cartBefore = carts.get(CLIENT);
        mvc.perform(post("/api/cart/items/batch").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content(request))
                .andExpect(status().isConflict()).andExpect(jsonPath("code").value("INSUFFICIENT_STOCK"));
        assertThat(carts.get(CLIENT)).isEqualTo(cartBefore);
    }

    @Test
    void cartBatchRequiresConfirmationAndRollsBackReplacementWhenPriceChanges() {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        UUID another = dish(1);
        UUID secondOwner = insertUser("meal-plan-second@example.test", "KITCHEN");
        UUID secondKitchen = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status, accepting_orders, created_at)
                VALUES (?, ?, 'Другая', 'Описание', 'Контакты', 'Район', 'APPROVED', true, now())
                """, secondKitchen, secondOwner);
        jdbc.update("UPDATE dishes SET kitchen_id = ? WHERE id IN (?, ?)", secondKitchen, otherDishId, another);
        UUID last = otherDishId.compareTo(another) > 0 ? otherDishId : another;
        var items = List.of(otherDishId, another).stream()
                .map(id -> new CartBatchRequest.Item(id, 1, new BigDecimal("100")))
                .toList();
        var mixed = List.of(items.getFirst(), new CartBatchRequest.Item(dishId, 1, new BigDecimal("100")));
        var cartBefore = carts.get(CLIENT);

        conflict("CART_BATCH_KITCHEN_MISMATCH", () -> carts.addBatch(CLIENT, new CartBatchRequest(mixed, true)));
        conflict("CART_KITCHEN_MISMATCH", () -> carts.addBatch(CLIENT, new CartBatchRequest(items, false)));
        jdbc.update("UPDATE dishes SET price = 101 WHERE id = ?", last);
        conflict("MEAL_PLAN_PRICE_CHANGED", () -> carts.addBatch(CLIENT, new CartBatchRequest(items, true)));
        assertThat(carts.get(CLIENT)).isEqualTo(cartBefore);

        jdbc.update("UPDATE dishes SET price = 100 WHERE id = ?", last);
        var updated = carts.addBatch(CLIENT, new CartBatchRequest(items, true));
        assertThat(updated.kitchenId()).isEqualTo(secondKitchen);
        assertThat(updated.items()).extracting(CartItemResponse::dishId).containsExactlyInAnyOrder(otherDishId, another);
    }

    @Test
    void requestsWithInvalidHeadersAndParametersReturnStructured400() throws Exception {
        mvc.perform(post("/api/orders").with(user(CLIENT).roles("CLIENT")).with(csrf())
                .contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/dishes/not-a-uuid")).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/dishes?size=101")).andExpect(status().isBadRequest()).andExpect(jsonPath("code").exists());
    }

    @Test
    void legacyFingerprintRetriesRemainSafeAfterUpgrade() throws Exception {
        var request = new OrderCreateRequest("Адрес доставки\n79991111111", "79992222222", "Комментарий",
                request(dishId).items(), false, null);
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        var order = create(CLIENT, "legacy-key", request);
        String legacy = request.deliveryAddress() + "\n" + request.phone() + "\n" + request.comment()
                + "\nfalse\n\n" + dishId + ":1";
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(legacy.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        jdbc.update("UPDATE orders SET request_fingerprint = ? WHERE id = ?", hash, order.id());
        assertThat(create(CLIENT, "legacy-key", request).id()).isEqualTo(order.id());
        var collision = new OrderCreateRequest("Адрес доставки", "79991111111", "79992222222\nКомментарий",
                request.items(), false, null);
        conflict("IDEMPOTENCY_KEY_REUSED", () -> create(CLIENT, "legacy-key", collision));
        assertThat(stock()).isEqualTo(9);
    }

    @Test
    void fractionalQuantitiesAreRejectedRatherThanTruncated() throws Exception {
        mvc.perform(post("/api/cart/items").with(user(CLIENT).roles("CLIENT")).with(csrf())
                .contentType("application/json").content("{\"dishId\":\"" + dishId + "\",\"quantity\":1.5}"))
                .andExpect(status().isBadRequest());
        assertThat(count("cart_items")).isZero();
    }

    @Test
    void ratingsUseVisibleAnswersAndRoundToSpecification() {
        for (int rating : List.of(5, 4, 3)) {
            var order = checkout(CLIENT, "rating-key-" + rating);
            complete(order);
            reviews.create(CLIENT, order.id(), new OrderReviewRequest(List.of(
                    new ReviewItemRequest(order.items().getFirst().id(), rating, rating != 3, null))));
        }
        var summary = reviewQueries.summary(dishId);
        assertThat(summary.averageRating()).isEqualTo(4.0);
        assertThat(summary.repeatOrderPercent()).isEqualTo(67);
        assertThat(summary.reviewCount()).isEqualTo(3);
        assertThat(summary.repeatOrderResponses()).isEqualTo(3);
        reviews.hide(ADMIN, reviews.findVisibleByDish(dishId).getFirst().id(), "Причина");
        assertThat(reviewQueries.summary(dishId).reviewCount()).isEqualTo(2);
        assertThat(reviewQueries.summary(dishId).repeatOrderPercent()).isEqualTo(100);
    }

    @Test
    void parallelFirstCartCreationDoesNotLoseItems() throws Exception {
        var results = race(() -> carts.add(CLIENT, new CartItemRequest(dishId, 1, false)),
                () -> carts.add(CLIENT, new CartItemRequest(dishId, 1, false)));
        assertThat(results).allMatch(CartResponse.class::isInstance);
        assertThat(count("carts")).isEqualTo(1);
        assertThat(carts.get(CLIENT).items().getFirst().quantity()).isEqualTo(2);
        assertThat(stock()).isEqualTo(10);
    }

    @Test
    void concurrentReviewsAndModerationPreserveSingleRecords() throws Exception {
        var order = checkout(CLIENT, "review-race");
        complete(order);
        var request = new OrderReviewRequest(List.of(new ReviewItemRequest(order.items().getFirst().id(), 5, true, null)));
        var results = race(() -> reviews.create(CLIENT, order.id(), request), () -> reviews.create(CLIENT, order.id(), request));
        assertThat(results.stream().filter(List.class::isInstance)).hasSize(1);
        assertThat(results).contains("REVIEW_ALREADY_EXISTS");
        var review = reviews.findVisibleByDish(dishId).getFirst();
        var hidden = race(() -> reviews.hide(ADMIN, review.id(), "Причина 1"), () -> reviews.hide(ADMIN, review.id(), "Причина 2"));
        assertThat(hidden.stream().filter(ReviewResponse.class::isInstance)).hasSize(1);
        assertThat(hidden).contains("REVIEW_ALREADY_HIDDEN");
        assertThat(reviewQueries.summary(dishId).reviewCount()).isZero();
        assertThat(count("reviews")).isEqualTo(1);
    }

    @Test
    void catalogPaginationAndHiddenDishCompatibilityDoNotLeakOrFail() throws Exception {
        mvc.perform(get("/api/dishes?page=2147483647&size=100")).andExpect(status().isOk())
                .andExpect(jsonPath("content.length()").value(0)).andExpect(jsonPath("totalElements").value(2));
        jdbc.update("UPDATE dishes SET archived = true WHERE id = ?", dishId);
        conflict("DISH_NOT_FOUND", () -> recommendations.checkCompatibility(CLIENT, dishId));
        jdbc.update("UPDATE kitchens SET status = 'PENDING' WHERE id = ?", kitchenId);
        conflict("DISH_NOT_FOUND", () -> recommendations.checkCompatibility(CLIENT, otherDishId));
        mvc.perform(get("/api/dishes")).andExpect(status().isOk()).andExpect(jsonPath("content.length()").value(0));
    }
    @Test
    void reservationsFollowOrderLifecycleAndVersionsAdvanceOnce() {
        var order = checkout(CLIENT, "reservation-lifecycle");
        assertThat(order.version()).isZero();
        assertThat(reservationStatus(order)).isEqualTo("ACTIVE");
        for (OrderStatus next : List.of(OrderStatus.PREPARING, OrderStatus.DELIVERING, OrderStatus.COMPLETED)) {
            long previous = order.version();
            order = orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(next, previous, null));
            assertThat(order.version()).isEqualTo(previous + 1);
            assertThat(reservationStatus(order)).isEqualTo(next == OrderStatus.COMPLETED ? "CONSUMED" : "ACTIVE");
            assertThat(stock()).isEqualTo(9);
        }
        var completed = order;
        conflict("ORDER_NOT_CANCELLABLE", () -> orders.cancelByCustomer(CLIENT, completed.id(), completed.version()));
        conflict("INVALID_ORDER_TRANSITION", () -> orders.changeStatusByKitchen(OWNER, completed.id(),
                new OrderStatusRequest(OrderStatus.CANCELLED, completed.version(), "Поздняя отмена")));
        assertThat(reservationStatus(order)).isEqualTo("CONSUMED");
        assertThat(count("order_status_history")).isEqualTo(4);
    }

    @Test
    void staleVersionCannotChangeStatusOrReleaseStock() {
        var order = checkout(CLIENT, "stale-version");
        var preparing = orders.changeStatusByKitchen(OWNER, order.id(), new OrderStatusRequest(OrderStatus.PREPARING, 0L, null));
        conflict("ORDER_VERSION_CONFLICT", () -> orders.changeStatusByKitchen(OWNER, order.id(),
                new OrderStatusRequest(OrderStatus.DELIVERING, 0L, null)));
        conflict("ORDER_VERSION_CONFLICT", () -> orders.cancelByCustomer(CLIENT, order.id(), 0));
        assertThat(orders.getMine(CLIENT, order.id()).version()).isEqualTo(preparing.version());
        assertThat(reservationStatus(order)).isEqualTo("ACTIVE");
        assertThat(stock()).isEqualTo(9);
        assertThat(count("order_status_history")).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"expectedVersion\":-1}", "{\"expectedVersion\":0.5}"})
    void cancellationRequiresNonNegativeIntegerVersion(String body) throws Exception {
        var order = checkout(CLIENT, "cancel-input");
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        assertThat(reservationStatus(order)).isEqualTo("ACTIVE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLIENT", "KITCHEN"})
    void cancellationEndpointSupportsBothOwnersAndReturnsNewVersion(String role) throws Exception {
        var order = checkout(CLIENT, "http-cancel");
        var actor = user(role.equals("CLIENT") ? CLIENT : OWNER).roles(role);
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(actor).with(csrf())
                        .contentType("application/json").content("{\"expectedVersion\":0,\"reason\":\"Нет продуктов\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("status").value("CANCELLED"))
                .andExpect(jsonPath("version").value(1));
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(actor).with(csrf())
                        .contentType("application/json").content("{\"expectedVersion\":0,\"reason\":\"Повтор\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("code").value("ORDER_VERSION_CONFLICT"))
                .andExpect(jsonPath("currentVersion").value(1));
        assertThat(reservationStatus(order)).isEqualTo("RELEASED");
        assertThat(stock()).isEqualTo(10);
    }

    @Test
    void kitchenCancelRequiresReasonAndOwnership() throws Exception {
        var order = checkout(CLIENT, "kitchen-cancel");
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(user(OWNER).roles("KITCHEN")).with(csrf())
                        .contentType("application/json").content("{\"expectedVersion\":0}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("CANCELLATION_REASON_REQUIRED"));
        UUID otherOwner = insertUser("foreign-kitchen@example.test", "KITCHEN");
        jdbc.update("""
                INSERT INTO kitchens(id, owner_id, name, description, contacts, delivery_area, status, accepting_orders, created_at)
                VALUES (?, ?, 'Чужая', 'Описание', 'Контакты', 'Район', 'APPROVED', true, now())
                """, UUID.randomUUID(), otherOwner);
        mvc.perform(post("/api/orders/" + order.id() + "/cancel").with(user("foreign-kitchen@example.test").roles("KITCHEN")).with(csrf())
                        .contentType("application/json").content("{\"expectedVersion\":0,\"reason\":\"Причина\"}"))
                .andExpect(status().isNotFound());
        assertThat(reservationStatus(order)).isEqualTo("ACTIVE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CASH_ON_DELIVERY", "ONLINE_TEST"})
    void cancellationRollsBackStockReservationVersionAndHistoryOnFailure(PaymentMethod method) {
        var order = checkout(CLIENT, "cancel-rollback", method);
        jdbc.execute("""
                CREATE FUNCTION fail_cancel_history() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'injected cancellation failure'; END $$
                """);
        jdbc.execute("CREATE TRIGGER fail_cancel_history BEFORE INSERT ON order_status_history FOR EACH ROW EXECUTE FUNCTION fail_cancel_history()");
        try {
            assertThatThrownBy(() -> orders.cancelByCustomer(CLIENT, order.id(), order.version()))
                    .isInstanceOf(RuntimeException.class).hasStackTraceContaining("injected cancellation failure");
            assertThat(stock()).isEqualTo(9);
            assertThat(reservationStatus(order)).isEqualTo("ACTIVE");
            var unchanged = orders.getMine(CLIENT, order.id());
            assertThat(unchanged.version()).isZero();
            assertThat(unchanged.status()).isEqualTo(OrderStatus.CREATED);
            if (method == PaymentMethod.ONLINE_TEST) {
                assertThat(unchanged.payment().status()).isEqualTo(OrderPaymentResponse.Status.PAID);
                assertThat(unchanged.payment().refundedAt()).isNull();
            }
            assertThat(count("order_status_history")).isEqualTo(1);
        } finally {
            jdbc.execute("DROP TRIGGER fail_cancel_history ON order_status_history");
            jdbc.execute("DROP FUNCTION fail_cancel_history()");
        }
        orders.cancelByCustomer(CLIENT, order.id(), 0);
        assertThat(reservationStatus(order)).isEqualTo("RELEASED");
    }

    @Test
    void failedLoginReturnsStructuredErrorWithoutCredentials() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType("application/x-www-form-urlencoded")
                        .param("email", CLIENT).param("password", "wrong-password"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("message").isString())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("wrong-password"))));
    }

    @Test
    void onlyOwnerCanReadHiddenReviewsOfTheirOrder() throws Exception {
        var order = checkout(CLIENT, "own-hidden-review");
        complete(order);
        var review = reviews.create(CLIENT, order.id(), new OrderReviewRequest(List.of(
                new ReviewItemRequest(order.items().getFirst().id(), 5, true, "Текст автора")))).getFirst();
        reviews.hide(ADMIN, review.id(), "Причина модерации");
        String path = "/api/orders/" + order.id() + "/reviews";
        mvc.perform(get(path).with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(review.id().toString()))
                .andExpect(jsonPath("$[0].status").value("HIDDEN"))
                .andExpect(jsonPath("$[0].moderationReason").value("Причина модерации"));
        mvc.perform(get(path).with(user(OTHER).roles("CLIENT"))).andExpect(status().isNotFound());
        mvc.perform(get(path).with(user(OWNER).roles("KITCHEN"))).andExpect(status().isForbidden());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/dishes/" + dishId + "/reviews"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertThat(reviewQueries.summary(dishId).reviewCount()).isZero();
    }

    @Test
    void visiblePageCanRequestScoresOutsideFirstHundredRecommendations() throws Exception {
        preferences.update(CLIENT, new PreferenceRequest(Set.of(categoryId), Set.of(), Set.of(), null, null));
        for (int i = 0; i < 100; i++) dish(1);
        var last = recommendations.recommend(CLIENT, 1, 100).content().getLast().dish().id();
        mvc.perform(get("/api/recommendations").param("dishIds", last.toString())
                        .with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].dish.id").value(last.toString()))
                .andExpect(jsonPath("$.content[0].score").value(100));
        preferences.update(CLIENT, new PreferenceRequest(Set.of(categoryId), Set.of(), Set.of(ingredientId), null, null));
        mvc.perform(get("/api/recommendations").param("dishIds", last.toString())
                        .with(user(CLIENT).roles("CLIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(0));
        String tooMany = java.util.stream.IntStream.range(0, 101).mapToObj(i -> UUID.randomUUID().toString())
                .collect(java.util.stream.Collectors.joining(","));
        mvc.perform(get("/api/recommendations").param("dishIds", tooMany)
                        .with(user(CLIENT).roles("CLIENT"))).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0000000000", "+7 (777) 777-77-77"})
    void repeatedDigitPhoneIsRejectedWithoutCreatingOrder(String phone) throws Exception {
        carts.add(CLIENT, new CartItemRequest(dishId, 1, false));
        mvc.perform(post("/api/orders").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .header("Idempotency-Key", "invalid-phone-key").contentType("application/json")
                        .content("""
                                {"deliveryAddress":"Учебная улица, дом 10", "phone":"%s",
                                 "items":[{"dishId":"%s","quantity":1}]}
                                """.formatted(phone, dishId)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PHONE"));
        assertThat(count("orders")).isZero();
        assertThat(count("reservations")).isZero();
        assertThat(carts.get(CLIENT).items()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0окшк", "0000000000", "wrong@", "a@b.test; 0000000000"})
    void kitchenRejectsInvalidContacts(String contacts) throws Exception {
        mvc.perform(post("/api/kitchens").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("""
                                {"name":"Кухня","description":"Домашние блюда","contacts":"%s","deliveryArea":"Центр","pickupAddress":"Учебная улица, дом 1"}
                                """.formatted(contacts)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTACTS"))
                .andExpect(jsonPath("$.fields.contacts").isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"+7 (999) 123-45-67", "kitchen@example.test", "79991234567; kitchen@example.test"})
    void kitchenAcceptsPhoneOrEmail(String contacts) throws Exception {
        mvc.perform(post("/api/kitchens").with(user(CLIENT).roles("CLIENT")).with(csrf())
                        .contentType("application/json").content("""
                                {"name":"Кухня","description":"Домашние блюда","contacts":"%s","deliveryArea":"Центр","pickupAddress":"Учебная улица, дом 1"}
                                """.formatted(contacts)))
                .andExpect(status().isCreated());
    }

}
