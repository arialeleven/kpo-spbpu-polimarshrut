Курсовой проект по дисциплине «Конструирование программного обеспечения», СПбПУ, 2026.

# ПолиМаршрут
Веб-сервис расписания СПбПУ: показывает пары группы на день на 3D-карте района Политеха.

|Участники|
|-|
|Асафов Андрей Николаевич|
|Кабанов Илья Николаевич|
|Масловский Владислав Артёмович|
|Черкасов Никита Алексеевич|

Группа 5130904/40104

## Определение проблемы
Студентам первого курса тяжело запомнить все корпуса где находятся их пары, и дальше в течении обучения могут появляться пары в новых корпусах, о которых студенты прежде не знали, из-за большого колличества корпусов в нашем университете.

## Выработка требований
### Пользовательские истории
1. **Когда** я смотрю расписание на день, **я хочу** видеть на карте маршрут между корпусами соседних пар.
2. **Когда** я снова открываю сайт, **я хочу**, чтобы мои группы уже были сохранены,
   **чтобы** не искать их каждый раз.
3. **Когда** мне нужно найти незнакомый корпус, **я хочу** увидеть его на 3D-карте вместе с ближайшими остановками и станциями метро,
   **чтобы** быстро сориентироваться на месте.

### Оценка нагрузки и хранения

| Параметр | Оценка |
|---|---|
| Пользователи | 10 000 в сутки (в СПбПУ около 30 000 студентов) |
| Запросы к API | ~3 открытия в день × ~3 запроса ≈ 90 000 запросов в сутки; в среднем ~1 запрос/с, в утренний пик до ~15 запросов/с |
| Группы | ~5 000 учебных групп в ruz |
| Срок хранения | 5 лет: расписания прошлых семестров не удаляются |

Подробный расчёт соотношения чтения и записи, трафика и объёма диска — на этапе проектирования.

## Технологический стек

Серверная часть пишется на Java.

| Часть | Технология |
|---|---|
| Язык | Java 21 (LTS) |
| HTTP-сервер | `com.sun.net.httpserver.HttpServer` |
| HTTP-клиент к ruz | `java.net.http.HttpClient` |
| База данных | PostgreSQL 18, через JDBC |
| Сборка | Maven |
| Обратный прокси | NGINX |
| UI | Web: HTML/JS |
| Внешние зависимости | API расписания [ruz.spbstu.ru](https://ruz.spbstu.ru/), API OpenStreetMap |
| Unit-тесты | JUnit 5 |
| Интеграционные тесты | JUnit 5 |
| Сборка и запуск | Docker Compose |
| CI | GitHub Actions|

## Предварительная архитектура

```mermaid
flowchart LR
    user(["Студент"]) -- "HTTPS" --> nginx
    subgraph compose["Docker контейнер"]
        nginx["nginx<br/> страница, /api"]
        app["app — Java 21<br/>HTTP API"]
        db[("PostgreSQL<br/>группы, пары,<br/>журнал загрузок")]
        nginx -- "HTTP /api" --> app
        app -- "JDBC" --> db
    end
    app -- "HTTPS/JSON<br/>раз в сутки и при отсутствии в базе данных" --> ruz["ruz.spbstu.ru<br/>API расписания"]
```

## Разработка архитектуры и детальное проектирование

### Характер нагрузки на сервис
 
| | Расчёт | Итого |
|---|---|---|
| Чтение | ~3 открытия × ~3 запроса × 10 000 пользователей | 90 000 запросов в сутки, пик ~15 запросов/с |
| Запись | ночью ~4 000 групп × 2 недели + ~4 500 загрузок по запросу | ~12 500 транзакций в сутки |
| **R/W** | 90 000 / 12 500 | **≈ 7 : 1** |
| Трафик API | 90 000 × ~2 КБ | ~180 МБ в сутки |
| Трафик статики | карта ~250 КБ, кэшируется браузером | ~0,8 ГБ в сутки |
| Трафик к ruz | 12 500 × ~30 КБ | ~375 МБ в сутки |
| Диск | 5 000 групп × 20 пар × 36 недель × 5 лет × ~250 Б | ~4,5 ГБ |
 
Объём базы зависит от числа групп, а не пользователей.
 
### Диаграммы C4
 
**Уровень 1 — контекст системы**
 
```mermaid
flowchart LR
    student["<b>Студент</b><br/><i>[Человек]</i><br/><br/>Смотрит пары группы<br/>и маршруты между корпусами"]
    sys["<b>ПолиМаршрут</b><br/><i>[Программная система]</i><br/><br/>Пары группы на 3D-карте<br/>района Политеха"]
    ruz["<b>ruz.spbstu.ru</b><br/><i>[Внешняя система]</i><br/><br/>API расписания СПбПУ"]
    student -- "Открывает сайт<br/>[HTTPS]" --> sys
    sys -- "Загружает расписание групп<br/>[HTTPS/JSON]" --> ruz
    classDef person fill:#08427b,stroke:#052e56,color:#fff
    classDef system fill:#1168bd,stroke:#0b4884,color:#fff
    classDef external fill:#999999,stroke:#6b6b6b,color:#fff
    class student person
    class sys system
    class ruz external
```
 
**Уровень 2 — контейнеры**
 
```mermaid
flowchart LR
    student["<b>Студент</b><br/><i>[Человек]</i>"]
    subgraph boundary["ПолиМаршрут [docker compose]"]
        direction TB
        nginx["<b>nginx</b><br/><i>[Контейнер: обратный прокси]</i><br/><br/>Отдаёт страницу,<br/>TLS, проксирует /api"]
        app["<b>app</b><br/><i>[Контейнер: Java 21, HttpServer]</i><br/><br/>Поток HTTP и<br/>поток синхронизации"]
        db[("<b>База данных</b><br/><i>[Контейнер: PostgreSQL 18]</i><br/><br/>Группы, пары,<br/>журнал загрузок")]
    end
    ruz["<b>ruz.spbstu.ru</b><br/><i>[Внешняя система]</i><br/><br/>API расписания"]
    student -- "Страница и запросы<br/>[HTTPS]" --> nginx
    nginx -- "/api<br/>[HTTP]" --> app
    app -- "Чтение и запись<br/>[JDBC]" --> db
    app -- "Раз в сутки и при<br/>отсутствии данных<br/>[HTTPS/JSON]" --> ruz
    classDef person fill:#08427b,stroke:#052e56,color:#fff
    classDef container fill:#438dd5,stroke:#2e6295,color:#fff
    classDef external fill:#999999,stroke:#6b6b6b,color:#fff
    class student person
    class nginx,app,db container
    class ruz external
    style boundary fill:none,stroke:#444,stroke-dasharray:5 5
```
 
### Контракты API и требования ко времени отклика
 
| Запрос | Ответ |
|---|---|
| `GET /api/groups/search?q=5130904` | `[{id, name, faculty}]` |
| `GET /api/groups/{id}/day?date=2026-11-16` | `{group, date, fetchedAt, lessons: [{start, end, subject, type, teacher, buildingId, room}]}` |
 
Ошибки: `400` — неверные параметры, `404` — группы нет, `502` — в базе пусто и ruz не ответил.
 
| Случай | Время отклика, p95 |
|---|---|
| Данные в базе | ≤ 100 мс |
| Нужна загрузка из ruz | ≤ 5 с (таймаут) |
 
### Схема базы данных
 
```mermaid
erDiagram
    study_group ||--o{ lesson : "id = group_id"
    study_group ||--o{ week_sync : "id = group_id"
    study_group {
        int id PK "id группы в ruz"
        text name "5130904/40104"
        text faculty
    }
    lesson {
        bigint id PK
        int group_id FK
        date day
        time time_start
        time time_end
        text subject
        text lesson_type
        text teacher
        int building_id "id корпуса в ruz"
        text room
    }
    week_sync {
        int group_id PK, FK
        date week_start PK
        timestamptz fetched_at
        text status "ok / error"
    }
```
 
- Индекс `lesson (group_id, day)`; `week_sync` — когда загружена неделя группы.
- Запрос дня — чтение по индексу, меньше 1 мс; текущие недели (~40 МБ) целиком в кэше PostgreSQL.
- Запись идёт ночью, неделя заменяется одной транзакцией.
### Схема масштабирования при росте нагрузки в 10 раз
 
100 000 пользователей, пик ~150 запросов/с. Растут запросы и трафик; база и нагрузка на ruz — нет.
 
```mermaid
flowchart LR
    users(["Студенты"]) -- "HTTPS" --> nginx["nginx<br/>кэш /api на 60 с"]
    nginx --> app1["app 1"]
    nginx --> app2["app N"]
    app1 & app2 -- "запись" --> primary[("PostgreSQL<br/>основная")]
    app1 & app2 -- "чтение" --> replica[("PostgreSQL<br/>реплика")]
    primary -. "репликация" .-> replica
```
 
1. Несколько копий `app`; неделю для синхронизации берёт одна копия (`SELECT … FOR UPDATE SKIP LOCKED`).
2. Реплика PostgreSQL для чтения.

## Инструкция по сборке и запуску

### Требования

* Docker Engine 24+ и Docker Compose v2
* Для запуска Maven вне контейнера: JDK 21 (LTS) и Maven 3.9+

### Запуск через Docker Compose

Из корня репозитория:

```bash
docker compose up --build -d
```

Проверяется статус контейнеров и здоровье API:

```bash
docker compose ps
curl -s http://localhost/api/health
```

Интерфейс открывается по адресу `http://localhost`.

Остановка:

```bash
docker compose down
docker compose down -v
```

### Локальная сборка бэкенда

```bash
cd backend
mvn clean package -DskipTests
```

JAR собирается в `backend/target/polymarshrut-backend-0.1.0-SNAPSHOT.jar`.

---

## Инструкция по тестированию

Тесты написаны на JUnit 5 (`org.junit.jupiter:junit-jupiter:5.11.4`).

### Модульные и интеграционные тесты

Без внешних сервисов (используются `HttpServer`, `InMemoryScheduleStore` и заглушка `RuzClient`):

```bash
cd backend
mvn test -Dtest=ScheduleServiceUnitTest,ScheduleUserStoryIntegrationTest
```

### Тестирование проксирования через NGINX

При поднятом через `docker compose up --build -d` стеке:

```bash
cd backend
BASE_URL=http://localhost mvn test -Dtest=NginxProxyTest
```

---

## Общий отчёт по тестированию

### Результаты проверок

| Тест / проверка | Тип | Что проверялось | Результат |
| --- | --- | --- | --- |
| `ScheduleServiceUnitTest` (3 теста) | Модульный | Чтение из свежего кэша без вызова RUZ, fallback на устаревший кэш при сбое RUZ, ошибка при пустом кэше и недоступном RUZ | Пройдено (3/3) |
| `ScheduleUserStoryIntegrationTest` | Интеграционный | Поиск группы (`/api/groups/search`), получение расписания дня с `buildingId`, чтение из кэша при падении RUZ, коды `502` и `400` | Пройдено (1/1) |
| `NginxProxyTest` (4 теста) | Системный / E2E | Раздача `/` и `/data.js` через NGINX, проксирование `/api/groups/search` и `/api/groups/{id}/day` (не `404`) | Пройдено (4/4) |
| Проверка в браузере + API RUZ | Ручная / E2E | Поиск групп `5130904/40104` и `5130904/40102`, загрузка расписания, сохранение в `localStorage`, отображение на 3D-карте | Пройдено |

### Итог

Все 8 автоматизированных тестов JUnit 5 и ручная проверка с реальным API `ruz.spbstu.ru` прошли успешно.
