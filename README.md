# FoodFlow

Сервис заказа домашней еды от локальных кухонь. Клиент выбирает блюдо и оформляет заказ, кухня обрабатывает его, после выполнения клиент может оставить отзыв. Администратор модерирует кухни и отзывы.

[API](docs/API.md) · [ТЗ этапа 2](docs/FoodFlow_TZ_Stage2.docx) · [Диаграммы MVP](docs/diagrams/) · [Тест-план и результаты проверок](docs/TestPlan_Stage5.md)

## Локальный запуск

Нужны Docker Desktop или Docker Engine и Docker Compose 2.24.4+. При первой настройке скопируйте `.env.example` в `.env` и задайте собственный `POSTGRES_PASSWORD`. Для учебного администратора добавьте `SPRING_PROFILES_ACTIVE=local`, `ADMIN_EMAIL` и `ADMIN_PASSWORD` длиной 12–128 символов.

```sh
docker compose -f compose.yaml -f compose.dev.yaml up --build -d
curl --fail http://localhost:3000/api/health
```

В Windows вместо `curl` используйте `curl.exe`. Когда health вернёт `UP`, откройте [http://localhost:3000](http://localhost:3000). API и PostgreSQL доступны локально на портах 8080 и 5433. Для остановки выполните `docker compose -f compose.yaml -f compose.dev.yaml stop`. Данные остаются в томе PostgreSQL. Команда `down -v` удаляет том с БД.

### Демоданные

На чистой БД каталог пуст. Для заполнения в терминале задайте `ADMIN_EMAIL`, `ADMIN_PASSWORD` и `DEMO_PASSWORD` длиной 8–128 символов. С Python 3.9+ из корня проекта выполните `python3 scripts/demo.py` или `py -3 scripts/demo.py` в Windows.

Скрипт создаёт клиента `client@demo.test`, кухни `kitchen1@demo.test` — `kitchen3@demo.test` и 20 блюд. Используйте `DEMO_PASSWORD` для этих аккаунтов. Флаг `--smoke` дополнительно проводит заказ до выполнения и публикует отзыв. Используйте его на учебной БД. Адрес API меняется через `FOODFLOW_BASE_URL`, доверенный сертификат — через `FOODFLOW_CA_FILE`.

В корзине можно выбрать **оплату картой**. Нажмите «Оплатить», выберите сохранённую карту или добавьте её вымышленными реквизитами. Карты доступны в личном кабинете. FoodFlow хранит их последние четыре цифры и срок действия. После выполнения кабинет кухни покажет комиссию 10% и начисление. При отмене до приготовления тестовая оплата возвращается целиком, порции освобождаются.

### Показ уведомлений

1. Войдите клиентом и кухней в отдельных браузерных профилях. Откройте «Меню» → «Уведомления» и при желании включите учебные каналы.
2. Создайте заказ клиентом. Кухня получит уведомление о новом заказе. Примите заказ и проведите его до выполнения. Клиент увидит смену статусов без перезагрузки.
3. Откройте журнал клиента, перейдите к заказу по ссылке или нажмите «Отметить все прочитанными». Кнопка обновит счётчик во всём журнале. Меню можно оставить открытым при переходе между разделами.

Заказы обновляются через WebSocket. Пока соединение недоступно, списки в активной вкладке обновляются раз в 15 секунд. Email, SMS и Push работают в режиме симуляции. Журнал показывает, какие каналы были включены для каждого события.

## Тесты

| Что запустить | Папка | Команда |
| --- | --- | --- |
| Backend с JDK 21 и работающим Docker | `backend` | `./mvnw -B verify` или `.\mvnw.cmd -B verify` в PowerShell |
| Frontend с Node.js 20+ | `frontend` | `npm ci`, затем `npm test` и `npm run build` |

Testcontainers поднимает свою PostgreSQL 17. Отчёты Maven лежат в `backend/target/surefire-reports/`. Протокол приёмки MVP и проверки после MVP доступны в [Markdown](docs/TestPlan_Stage5.md), [Word](docs/FoodFlow_TestPlan_Stage5.docx) и [Excel](docs/FoodFlow_TestPlan_Stage5.xlsx).

## Разработка

Модульный монолит на Java 21 и Spring Boot, PostgreSQL и Flyway. Интерфейс на React, TypeScript и Vite. Nginx отдаёт SPA, проксирует REST API и соединение WebSocket на `/api/order-events`.

- **Backend.** Запустите сервис `postgres` из локального Compose. Откройте `backend/pom.xml` в IDE с JDK 21 или запустите `./mvnw spring-boot:run` из `backend`. Передайте `DB_PASSWORD`, равный `POSTGRES_PASSWORD`. По умолчанию используется `jdbc:postgresql://localhost:5433/foodflow`.
- **Frontend.** При запущенном backend выполните `npm ci` и `npm run dev` из `frontend`. Vite доступен на порту 5173 и проксирует `/api` на порт 8080. Другой адрес backend задаётся через `FOODFLOW_BACKEND_URL`.
- **Миграции.** Добавляйте изменения схемы новыми миграциями Flyway. Уже применённые файлы оставляйте в исходном виде.

## HTTPS и резервные копии

Для HTTPS положите `fullchain.pem` и `privkey.pem` в `.local/tls` или задайте `TLS_CERT_DIR`. Запустите `docker compose up --build -d` с базовым `compose.yaml`. Наружу публикуется Nginx на 443. Адрес и порт задаются через `HTTPS_BIND` и `HTTPS_PORT`.

Перед обновлением остановите backend и создайте копию через `bash scripts/db-backup.sh`. Для локального Compose в Bash задайте `export COMPOSE_FILE=compose.yaml:compose.dev.yaml`. Копии сохраняются в `.local/backups/`. Команда `bash scripts/db-restore.sh <файл.dump>` **заменяет содержимое текущей БД**. После восстановления запустите backend, чтобы Flyway применил недостающие миграции.
