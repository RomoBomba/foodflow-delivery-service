#!/usr/bin/env python3
"""Prepare the FoodFlow showcase catalog and optionally run the order and refund example."""
import argparse
import http.cookiejar
import json
import os
from pathlib import Path
import ssl
import sys
import urllib.error
import urllib.parse
import urllib.request


class ApiError(Exception):
    def __init__(self, status, code):
        super().__init__(f"HTTP {status}: {code}")
        self.status = status


class Api:
    def __init__(self, base):
        self.base = base.rstrip("/")
        context = ssl.create_default_context(cafile=os.environ.get("FOODFLOW_CA_FILE"))
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPSHandler(context=context),
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.csrf = None
        self.csrf_header = None
        self.refresh_csrf()

    def refresh_csrf(self):
        token = self.call("GET", "/api/auth/csrf")
        self.csrf, self.csrf_header = token["token"], token["headerName"]

    def call(self, method, path, body=None, form=False, headers=None):
        headers = dict(headers or {})
        data = None
        if body is not None:
            data = (urllib.parse.urlencode(body) if form else json.dumps(body)).encode()
            headers["Content-Type"] = "application/x-www-form-urlencoded" if form else "application/json"
        if method != "GET" and self.csrf:
            headers[self.csrf_header] = self.csrf
        request = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with self.opener.open(request, timeout=20) as response:
                content = response.read()
                return json.loads(content) if content else None
        except urllib.error.HTTPError as error:
            try:
                code = json.loads(error.read()).get("code", "REQUEST_REJECTED")
            except (ValueError, AttributeError):
                code = "REQUEST_REJECTED"
            raise ApiError(error.code, code) from None

    def login(self, email, password):
        self.call("POST", "/api/auth/login", {"email": email, "password": password}, form=True)
        self.refresh_csrf()

    def register_and_login(self, email, password):
        created = False
        try:
            self.call("POST", "/api/auth/register", {"email": email, "password": password})
            created = True
        except ApiError as error:
            if error.status != 409:
                raise
        self.login(email, password)
        return created


CATALOG = Path(__file__).with_name("demo-catalog.json")
SHOWCASE_ORDER = "Демопоказ FoodFlow: доставка и отзыв"
SHOWCASE_REFUND = "Демопоказ FoodFlow: полный возврат"


def verify_photos(api, public_base, kitchens):
    for kitchen in kitchens:
        for dish in kitchen["dishes"]:
            url = f"{public_base}/demo-photos/{dish['photoFile']}"
            with api.opener.open(urllib.request.Request(url, method="HEAD"), timeout=15) as photo:
                if photo.headers.get_content_type() != "image/webp":
                    raise RuntimeError(f"Фотография блюда недоступна на веб-стенде: {dish['name']}")


def prepare_client(api, client, categories, ingredients):
    api.call("PUT", "/api/auth/me/profile", {"firstName": client["firstName"], "lastName": client["lastName"]})
    api.call("PUT", "/api/auth/me/delivery", {"deliveryAddress": client["deliveryAddress"], "phone": client["phone"]})
    api.call("PUT", "/api/preferences", {
        "favoriteCategoryIds": [categories[name] for name in client["favoriteCategories"]],
        "favoriteIngredientIds": [ingredients[name] for name in client["favoriteIngredients"]],
        "excludedIngredientIds": [ingredients[name] for name in client["excludedIngredients"]],
    })
    api.call("PUT", "/api/notifications/settings", {"email": True, "sms": False, "push": True})


def prepare_kitchen(base, admin, spec, demo_password):
    kitchen = Api(base)
    kitchen.register_and_login(spec["email"], demo_password)
    try:
        info = kitchen.call("GET", "/api/kitchens/me")
    except ApiError as error:
        if error.status != 404:
            raise
        fields = ("name", "description", "contacts", "deliveryArea", "pickupAddress")
        info = kitchen.call("POST", "/api/kitchens", {field: spec[field] for field in fields})
    if info["status"] == "PENDING":
        admin.call("POST", f"/api/admin/kitchens/{info['id']}/approve", {
            "kitchenDetailsVerified": True, "contactsVerified": True, "deliveryAreaVerified": True,
            "legacyPickupAddress": spec["pickupAddress"] if not info.get("pickupAddress") else None,
        })
        kitchen.login(spec["email"], demo_password)
    elif info["status"] != "APPROVED":
        raise RuntimeError(f"Кухня «{spec['name']}» отклонена или заблокирована")
    if not info["acceptingOrders"]:
        kitchen.call("PATCH", "/api/kitchens/me/availability", {"acceptingOrders": True})
    return kitchen


def populate_menu(kitchen, dishes, public_base, categories, ingredients):
    existing = {dish["name"]: dish for dish in kitchen.call("GET", "/api/kitchens/me/dishes")}
    for spec in dishes:
        if spec["name"] in existing:
            continue
        existing[spec["name"]] = kitchen.call("POST", "/api/kitchens/me/dishes", {
            "name": spec["name"],
            "description": spec["description"],
            "categoryId": categories[spec["category"]],
            "ingredientIds": [ingredients[name] for name in spec["ingredients"]],
            "price": spec["price"],
            "weightGrams": spec["weight"],
            "kcalPerPortion": spec["kcal"],
            "availablePortions": spec["stock"],
            "photoUrl": f"{public_base}/demo-photos/{spec['photoFile']}",
        })
    return existing[dishes[0]["name"]]


def checkout(client, dish, card_id, contact, comment, key):
    existing = next((order for order in client.call("GET", "/api/orders") if order["comment"] == comment), None)
    if existing is not None:
        return existing

    items = [{"dishId": dish["id"], "quantity": 1}]
    cart_items = [{"dishId": line["dishId"], "quantity": line["quantity"]}
                  for line in client.call("GET", "/api/cart")["items"]]
    if not cart_items:
        client.call("POST", "/api/cart/items", items[0])
    elif cart_items != items:
        raise RuntimeError("Для демозаказа нужна пустая корзина учебного клиента")

    body = {"deliveryAddress": contact["deliveryAddress"], "phone": contact["phone"], "items": items,
            "comment": comment, "paymentMethod": "ONLINE_TEST", "paymentCardId": card_id}
    headers = {"Idempotency-Key": key}
    order = client.call("POST", "/api/orders", body, headers=headers)
    repeated = client.call("POST", "/api/orders", body, headers=headers)
    if repeated["id"] != order["id"] or order["payment"]["status"] != "PAID":
        raise RuntimeError("Не подтверждена учебная оплата или идемпотентность заказа")
    return order


def smoke_orders(client, kitchen, dish, contact):
    card = client.call("POST", "/api/payment-cards", {"lastFour": "4242", "expiry": "12/30"})
    order = checkout(client, dish, card["id"], contact, SHOWCASE_ORDER, "foodflow-showcase-delivery-v1")
    for previous, status in (("CREATED", "PREPARING"), ("PREPARING", "DELIVERING"), ("DELIVERING", "COMPLETED")):
        if order["status"] == previous:
            order = kitchen.call("PATCH", f"/api/kitchens/me/orders/{order['id']}/status",
                                 {"status": status, "expectedVersion": order["version"]})
    order = client.call("GET", f"/api/orders/{order['id']}")
    if order["status"] != "COMPLETED" or not (order.get("delivery") or {}).get("startedAt"):
        raise RuntimeError("Учебный маршрут или завершение заказа не сохранены")

    item = order["items"][0]
    if not item["photoUrl"]:
        raise RuntimeError("Фото блюда отсутствует в данных для формы отзыва")
    path = f"/api/orders/{order['id']}/reviews"
    reviews = client.call("GET", path)
    review = next((entry for entry in reviews if entry["orderItemId"] == item["id"]), None)
    if review is None:
        (review,) = client.call("POST", path, {"items": [{
            "orderItemId": item["id"], "rating": 5, "reordered": True,
            "text": "Суп приехал горячим. Понравились запечённая тыква и хрустящие семечки.",
        }]})
    if not any(entry["id"] == review["id"] for entry in client.call("GET", f"/api/dishes/{dish['id']}/reviews")):
        raise RuntimeError("Отзыв отсутствует в публичной выдаче")

    refund = checkout(client, dish, card["id"], contact, SHOWCASE_REFUND, "foodflow-showcase-refund-v1")
    if refund["status"] == "CREATED":
        reserved_stock = client.call("GET", f"/api/dishes/{dish['id']}")["availablePortions"]
        refund = client.call("POST", f"/api/orders/{refund['id']}/cancel", {"expectedVersion": refund["version"]})
        if client.call("GET", f"/api/dishes/{dish['id']}")["availablePortions"] != reserved_stock + 1:
            raise RuntimeError("Отмена не восстановила остаток блюда")
    if (refund["status"] != "CANCELLED" or refund["payment"]["status"] != "REFUNDED"
            or refund["payment"]["refundedAmount"] != refund["totalPrice"]):
        raise RuntimeError("Учебный возврат не совпадает с полной стоимостью заказа")
    print(f"Доставка и отзыв: {order['id']}. Полный возврат: {refund['id']}.")


def seed(base, admin_email, admin_password, demo_password, smoke, public_base=None):
    catalog = json.loads(CATALOG.read_text(encoding="utf-8"))
    public_base = (public_base or base).rstrip("/")
    admin = Api(base)
    admin.login(admin_email, admin_password)
    verify_photos(admin, public_base, catalog["kitchens"])
    categories = {item["name"]: item["id"] for item in admin.call("GET", "/api/categories")}
    ingredients = {item["name"]: item["id"] for item in admin.call("GET", "/api/ingredients")}
    client = Api(base)
    if client.register_and_login(catalog["client"]["email"], demo_password):
        prepare_client(client, catalog["client"], categories, ingredients)
    menus = []
    for spec in catalog["kitchens"]:
        kitchen = prepare_kitchen(base, admin, spec, demo_password)
        dish = populate_menu(kitchen, spec["dishes"], public_base, categories, ingredients)
        menus.append((kitchen, dish))
        print(f"{spec['name']}: {len(spec['dishes'])} демоблюд ({spec['email']})")
    print(f"Клиент: {catalog['client']['email']}")
    if smoke:
        first_kitchen, first_dish = menus[0]
        smoke_orders(client, first_kitchen, first_dish, catalog["client"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--smoke", action="store_true", help="complete a demo delivery and a separate refund")
    args = parser.parse_args()
    names = ("ADMIN_EMAIL", "ADMIN_PASSWORD", "DEMO_PASSWORD")
    if any(not os.environ.get(name) for name in names):
        parser.error("Задайте ADMIN_EMAIL, ADMIN_PASSWORD и DEMO_PASSWORD в окружении")
    if not 8 <= len(os.environ["DEMO_PASSWORD"]) <= 128:
        parser.error("DEMO_PASSWORD должен содержать 8–128 символов")
    try:
        seed(os.environ.get("FOODFLOW_BASE_URL", "http://localhost:3000"),
             *(os.environ[name] for name in names), args.smoke, os.environ.get("FOODFLOW_DEMO_PUBLIC_URL"))
    except (ApiError, RuntimeError, KeyError, urllib.error.URLError) as error:
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
