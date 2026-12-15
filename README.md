<div align="center">

# Campus Lost & Found

**Geospatial, real-time lost-and-found platform built for high-density university campuses.**

[![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.7-6DB33F?logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Spring Security](https://img.shields.io/badge/Spring%20Security-6-6DB33F?logo=springsecurity&logoColor=white)](https://spring.io/projects/spring-security)
[![Hibernate](https://img.shields.io/badge/Hibernate-JPA-59666C?logo=hibernate&logoColor=white)](https://hibernate.org/)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Apache Maven](https://img.shields.io/badge/Maven-3.9%2B-C71A36?logo=apachemaven&logoColor=white)](https://maven.apache.org/)
[![HTML5](https://img.shields.io/badge/HTML5-E34F26?logo=html5&logoColor=white)](https://developer.mozilla.org/en-US/docs/Web/HTML)
[![CSS3](https://img.shields.io/badge/CSS3-1572B6?logo=css3&logoColor=white)](https://developer.mozilla.org/en-US/docs/Web/CSS)
[![JavaScript](https://img.shields.io/badge/JavaScript-ES6%2B-F7DF1E?logo=javascript&logoColor=black)](https://developer.mozilla.org/en-US/docs/Web/JavaScript)
[![Leaflet](https://img.shields.io/badge/Leaflet-1.9.4-199900?logo=leaflet&logoColor=white)](https://leafletjs.com/)
[![Chart.js](https://img.shields.io/badge/Chart.js-4.4.4-FF6384?logo=chartdotjs&logoColor=white)](https://www.chartjs.org/)
[![STOMP](https://img.shields.io/badge/SockJS%20%2B%20STOMP-2.3.3-010101)](#)

[Architecture](#-system-architecture) •
[Screenshots](#-screenshots) •
[Capabilities](#-core-capabilities) •
[Security](#-security--hardening) •
[Campus Map](#-campus-zone-coverage) •
[API Reference](#-api-reference) •
[Quick Start](#-quick-start)

</div>

---

## Overview

**Campus Lost & Found** replaces fragmented WhatsApp groups and paper logbooks with an audited, map-driven recovery workflow. Students report lost or found belongings with interactive campus pins, automatically match against active reports via fuzzy + geospatial scoring, chat securely in real time, and verify physical handovers using one-time `CLF-XXXX` codes or security desk deposits.

> **Monorepo Layout:** Production Spring Boot backend + embedded UI in [`backend/`](backend), mirrored standalone frontend assets in [`frontend/`](frontend).

---

## Screenshots

### Landing Page & Live Noticeboard
![Campus Lost & Found Landing Page](docs/screenshots/01-landing-home.png)

### Discover Board (Light & Dark Themes)
<table>
  <tr>
    <td><strong>Light Mode Feed</strong><br/><img src="docs/screenshots/02-discover-grid.png" alt="Discover Board Light Mode" /></td>
    <td><strong>Dark Mode Feed</strong><br/><img src="docs/screenshots/06-dark-mode.png" alt="Discover Board Dark Mode" /></td>
  </tr>
</table>

### Smart Matching & Security Desks Leaderboard
<table>
  <tr>
    <td><strong>100% Smart Match Detection</strong><br/><img src="docs/screenshots/03-smart-match-modal.png" alt="Smart Match Item Modal" /></td>
    <td><strong>Handover Desks & Top Campus Helpers</strong><br/><img src="docs/screenshots/05-desks-leaderboard.png" alt="Desks and Top Campus Helpers Leaderboard" /></td>
  </tr>
</table>

### Interactive Campus Map, QR Flyer & Admin Command Console
<table>
  <tr>
    <td><strong>Campus Map & Nearest Security Desk</strong><br/><img src="docs/screenshots/04-campus-map.png" alt="Interactive Campus Map with Nearest Desk and Item Pin Popup" /></td>
    <td><strong>Printable QR Notice Flyer</strong><br/><img src="docs/screenshots/07-qr-poster.png" alt="Printable QR Campus Notice Flyer Modal" /></td>
  </tr>
</table>

### Admin Operations & Analytics Console
![Admin Operations Overview & Analytics](docs/screenshots/08-admin-overview.png)

---

## System Architecture

```mermaid
flowchart LR
    UI["Web UI & Admin Console<br/>(Leaflet Maps · Chart.js · SockJS/STOMP)"]
    SEC["Spring Security Layer<br/>(JwtAuthenticationFilter · LoginRateLimiter · CORS)"]
    WS["STOMP ChannelInterceptor<br/>(JWT CONNECT · Topic Isolation)"]
    CTRL["REST & WS Controllers<br/>(Auth · Items · Claims · Campus · Admin · Chat)"]
    SVC["Domain Services<br/>(ItemService · ClaimService · MatchUtil · NotificationService)"]
    DB[("MySQL 8.0<br/>Users · Items · Claims · Watches · AuditLog")]
    FS[("Local Media Store<br/>uploads/")]

    UI -->|HTTPS REST + Bearer JWT| SEC --> CTRL
    UI -->|WSS / SockJS STOMP| WS --> CTRL
    CTRL --> SVC
    SVC --> DB
    SVC --> FS
    SVC -.->|Gmail SMTP Alerts| UI
```

---

## Core Capabilities

### 1. Geospatial Campus Reporting & Custody Tracking
- **57 Mapped Campus Zones & 21 Departments** (`CampusZoneCatalog`) with exact latitude/longitude telemetry, security desk routing (`/api/campus/desks`), and Haversine near-me distance sorting.
- **Custody Chain Visibility**: Items explicitly track `WITH_FINDER` vs. `DEPOSITED_AT_DESK` custody states alongside `URGENT` priority flags for high-value items (IDs, keys, laptops, medical gear).
- **Printable QR Notice Flyers**: Instant `?item=<id>` deep-link QR poster generation for physical bulletin boards around blocks and hostels.

### 2. Smart Matching & Watchlist Alerts
- **Multi-Signal Matching Engine** (`MatchUtil`): Pairs `LOST` and `FOUND` listings using Levenshtein title similarity, Haversine pin proximity, zone alignment, category match, and temporal distance — returning transparent match reasons (`Title Keywords`, `Same Zone`, `Nearby Pin`, `Same Category`).
- **Automated Watchlist Alerts** (`/api/watches`): Students register keyword/category/zone watches and receive instant persisted notifications + optional SMTP emails whenever matching `FOUND` items are posted.

### 3. Verified Claim & `CLF-XXXX` Handover Workflow
- Claimants submit ownership proof descriptions, verification answers, and optional image evidence (with ability to withdraw pending claims).
- Approving a claim generates a unique `CLF-XXXX` handover code verified by the finder/desk via `POST /api/items/{id}/verify-handover` before marking the item `RETURNED`.
- Server-side state guards enforce `409 Conflict` if a resolved claim or already-returned item is modified again.

### 4. Real-Time STOMP Chat & Community Leaderboard
- **User-Scoped STOMP Messaging** (`/ws-chat`): Real-time chat persisted to MySQL (`ChatMessageController`) with one-click handover quick templates.
- **Finder Leaderboard** (`/api/items/leaderboard`): Recognizes top verified finders across the campus community.

### 5. Admin Command Console (`/admin.html`)
- Live KPI overview, Chart.js status distribution and campus hotspot analytics (`/api/admin/analytics`).
- Claims verification queue with image lightbox, item status moderation, user active/role governance, campus-wide alert broadcasts, audit log inspection (`/api/admin/audit-logs`), and downloadable CSV exports (`items.csv`, `claims.csv`).

---

## Security & Hardening

Built with defense-in-depth defaults suitable for production deployment:

| Control | Implementation |
|---|---|
| **Stateless JWT Auth** | HMAC-SHA256 tokens (`JwtService` + `JwtAuthenticationFilter`) with BCrypt password hashing. |
| **Institutional Domain Gate** | `app.auth.campus-only=true` restricts signup, login, and OAuth to verified campus domains (`ALLOWED_EMAIL_DOMAINS`) + designated admin accounts. |
| **Brute-Force Protection** | Sliding-window `LoginRateLimiter` (`12` failed attempts per `300s` per `IP:email`) returns `HTTP 429 Too Many Requests`. |
| **WebSocket Authorization** | STOMP `ChannelInterceptor` validates JWT on `CONNECT`, isolates `SUBSCRIBE` strictly to `/topic/chat.<sanitizedEmail>`, enforces auth on `SEND`, and binds `senderEmail` from `Principal.getName()`. |
| **Public PII Redaction** | Nested `Item.user` serialization suppresses `password`, `phone`, `registerNumber`, `hostelOrBlock`, `role`, `active`, `createdAt`, `claims`, and `items` via `@JsonIgnoreProperties`. |
| **Upload & XSS Validation** | `ImageUploadController` verifies `image/*` MIME headers, binary magic signatures (`PNG`, `JPG/JPEG`, `GIF`, `WEBP`), and canonical path boundaries; `sanitizeMediaUrl` blocks `javascript:` and `data:` URIs. |
| **HTTP & UI Guards** | Explicit `Referrer-Policy: STRICT_ORIGIN_WHEN_CROSS_ORIGIN`, frontend `withLock` double-submit prevention, and clean interval teardown on logout. |

---

## Campus Zone Coverage

All **57 mapped locations** in `CampusZoneCatalog` are organized into searchable categories:

- **Academic & Research Blocks**: `University Building (UB)`, `Tech Park (TP1 & TP2)`, `CRC`, `BEL`, `Hi-Tech Block`, `Sir C.V. Raman Block`, `Dr. A.P.J. Abdul Kalam Block`, `Bio Engineering Block`, `Architecture Block`, `Mechanical Blocks & Hangar`, `Aerospace Hangar`, `MBA Block`, `Law Block`, `Science & Humanities`, `Central Library`, `Dr. T.P. Ganesan Auditorium`
- **Food Courts & Campus Stores**: `Java Green`, `Vendhar Square`, `UB Canteen`, `Subway`, `Domino's Pizza`, `Slice of Life`, `Queen's Court`, `Sunny Days`, `Zinger & Butty`, `5 Star Chicken`, `Meat and Eat`, `Triangle`, `99 Cafe`, `Supermarket`, `Stationery Stores`, `Banks & ATMs`
- **Boys Hostels**: `Paari`, `Kaari`, `Oori`, `Adhiyaman`, `Manoranjitham`, `Nelson Mandela`, `Sannasi`, `Agasthiyar`, `Began`, `N Block`, `Pierre Fauchard`
- **Girls Hostels**: `Kalpana Chawla`, `Meenakshi`, `Senbagam`, `Kopperundevi (M Block)`, `Mullai`, `Thamarai`, `Malligai`, `ESQ A & B`
- **Medical, Sports & Transit Gates**: `Medical Hospital`, `Dental Block`, `Pharmacy Block`, `Sports Ground`, `Clock Tower`, `Main Entrance Gate 4`, `Arch Gate`, `Bus Bay`

---

## Repository Structure

```text
campus-lost-and-found/
├── backend/
│   ├── pom.xml                          # Spring Boot 3.5.7 (Java 17) Maven build
│   └── src/
│       ├── main/java/com/example/campus_lost_and_found_backend/
│       │   ├── config/                  # SecurityConfig, WebSocketConfig, DataSeeder, GlobalExceptionHandler
│       │   ├── controller/              # Auth, Items, Claims, Campus, Chat, Watch, Notification, Upload, Admin
│       │   ├── model/                   # User, Item, Claim, ChatMessage, ItemWatch, Notification, AuditLog
│       │   ├── repository/              # Spring Data JPA repositories
│       │   ├── security/                # JwtService, JwtAuthenticationFilter, LoginRateLimiter
│       │   ├── service/                 # ItemService, ClaimService, NotificationService
│       │   ├── util/                    # CampusZoneCatalog (57 zones), MatchUtil
│       │   └── websocket/               # ChatSocketController
│       ├── main/resources/
│       │   ├── application.properties
│       │   ├── application-local.properties.example
│       │   └── static/                  # Production bundled UI (index.html, admin.html, css/, js/)
│       └── test/                        # Spring Security & integration tests (H2 profile)
├── frontend/                            # Mirrored standalone frontend workspace
│   ├── index.html
│   ├── admin.html
│   ├── css/campus-lost-and-found.css
│   └── js/ (app.js, admin.js)
├── .gitignore                           # Protects *.sql, *.env, uploads/, application-local.properties
└── LICENSE
```

---

## API Reference

<details>
<summary><strong>Authentication & Profile</strong> (<code>/api/auth</code>)</summary>

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/auth/signup` | Register a verified campus user |
| `POST` | `/api/auth/login` | Authenticate by email or NetID with rate limiting & issue JWT |
| `POST` | `/api/auth/forgot-password` | Request SHA-256 hashed 15-min password reset link (non-enumerating, rate limited) |
| `POST` | `/api/auth/reset-password` | Consume single-use reset token and update password |
| `GET` | `/api/auth/me` | Fetch authenticated user profile |
| `PUT` | `/api/auth/profile` | Update campus metadata (department, register number, hostel/block) |
| `PUT` | `/api/auth/change-password` | Update account password |

</details>

<details>
<summary><strong>Items, Campus Telemetry & Matching</strong> (<code>/api/items</code>, <code>/api/campus</code>)</summary>

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/items` | Filter public feed (status, category, zone, query, custody) with PII redacted |
| `POST` | `/api/items` | Create lost/found report + trigger watchlist match alerts |
| `GET` | `/api/items/{id}` | Retrieve item details |
| `PUT` | `/api/items/{id}` | Owner/Admin update report |
| `DELETE` | `/api/items/{id}` | Owner/Admin delete report |
| `GET` | `/api/items/{id}/matches` | Smart fuzzy + geospatial + temporal match candidates |
| `PUT` | `/api/items/{id}/return` | Mark item as returned |
| `POST` | `/api/items/{id}/verify-handover` | Verify `CLF-XXXX` handover code and complete return |
| `GET` | `/api/items/stats` & `/leaderboard` | Platform counters and verified finder rankings |
| `GET` | `/api/campus/zones` & `/desks` | Mapped campus zones, departments, and security desks |

</details>

<details>
<summary><strong>Claims, Watches, Chat & Media</strong></summary>

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/claims/make` | Submit ownership claim with verification answer & proof URL |
| `GET` | `/api/claims/mine` & `/item/{itemId}` | Inspect user claims or item claim queue |
| `PUT` | `/api/claims/{claimId}/approve` \| `/reject` | Approve (issues `CLF-XXXX` code) or reject pending claim |
| `DELETE` | `/api/claims/{claimId}` | Withdraw pending claim |
| `GET` / `POST` / `DELETE` | `/api/watches` | Manage saved lost-item watchlist alerts |
| `POST` / `GET` | `/api/messages/send`, `/history`, `/conversations` | Persisted user-to-user messaging & inbox threads |
| `GET` / `PUT` | `/api/notifications`, `/{id}/read`, `/read-all` | Persistent notification bell feed |
| `POST` | `/api/upload/image` | Authenticated image upload (MIME + magic-byte checked) |

</details>

<details>
<summary><strong>Admin Console Endpoints</strong> (<code>ROLE_ADMIN</code> required on <code>/api/admin/**</code>)</summary>

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/admin/analytics` | KPI totals, status breakdown, zone hotspots |
| `GET` / `PUT` | `/api/admin/users`, `/users/{id}/role`, `/toggle-active` | User governance & account activation |
| `GET` / `PUT` / `DELETE` | `/api/admin/items`, `/items/{id}/status`, `/approve` | Item moderation |
| `GET` / `PUT` / `DELETE` | `/api/admin/claims`, `/claims/{id}/approve`, `/reject` | Administrative claim arbitration |
| `GET` / `POST` | `/api/admin/audit-logs`, `/broadcast` | Audit trail & campus alert broadcasts |
| `GET` | `/api/admin/export/items.csv`, `/claims.csv` | RFC-friendly CSV data exports |

</details>

---

## Quick Start

### Prerequisites
- **Java 17+**
- **Maven 3.9+** (or included `backend/mvnw` wrapper)
- **MySQL 8.0** (create an empty `campus_lost_and_found` schema or import your local `.sql` dump — Hibernate `ddl-auto=update` & `DataSeeder` initialize schema and starter items automatically)

### 1. Configure Local Secrets
Copy [`application-local.properties.example`](backend/src/main/resources/application-local.properties.example) to `backend/src/main/resources/application-local.properties`:

```properties
spring.datasource.username=root
spring.datasource.password=your_mysql_password
app.jwt.secret=replace-with-a-32-plus-character-random-secret
spring.mail.username=your_sender@gmail.com
spring.mail.password=your_gmail_app_password
```

> **Confidentiality Guarantee:** `application-local.properties`, `*.sql`, `*.dump`, `.env*`, and `uploads/` are strictly gitignored and must never be committed to version control.

### 2. Run Locally

```powershell
cd backend
mvn spring-boot:run
```

Access the application at **`http://localhost:8095`** and the Admin Console at **`http://localhost:8095/admin.html`**.

### 3. Production Environment Variables

| Variable | Purpose | Default |
|---|---|---|
| `PORT` | HTTP server port | `8095` |
| `DATABASE_URL` | JDBC MySQL connection URI | `jdbc:mysql://localhost:3306/campus_lost_and_found?...` |
| `DB_USERNAME` / `DB_PASSWORD` | Database credentials | `root` / *(required)* |
| `JWT_SECRET` | HMAC-SHA256 signing key (32+ chars) | *(required)* |
| `CAMPUS_ONLY_AUTH` | Restrict auth to allowed campus domains | `true` |
| `ALLOWED_EMAIL_DOMAINS` | Comma-separated institutional email domain(s) | *(configured domain)* |
| `CAMPUS_ADMIN_EMAILS` | Comma-separated admin email allowlist | *(configured allowlist)* |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | SMTP credentials for watchlist/claim emails | *(optional)* |

---

## Build & Test

Run unit and security integration tests (runs isolated against in-memory H2 via Spring Test):

```powershell
mvn -f backend\pom.xml clean test package
```

Run the packaged production JAR:

```powershell
java -jar backend\target\campus-lost-and-found-backend-0.0.1-SNAPSHOT.jar
```
