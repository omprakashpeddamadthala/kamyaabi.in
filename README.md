# Kamyaabi

Online store for premium dry fruits: browse, order and pay online. This repository
holds the full stack behind [kamyaabi.in](https://kamyaabi.in).

- **Storefront:** search and category browsing, product pages with reviews and
  delivery estimates, wishlist, cart, coupons, Razorpay or cash-on-delivery checkout,
  order tracking, PDF invoices, blog.
- **Admin panel (`/admin`):** products, categories, orders, coupons, reviews, users,
  banners, gallery, blog, shipping, analytics and settings.
- **Sign-in:** Google, plus optional WhatsApp OTP that an admin can switch on.

**Contents:** [Architecture](#architecture) · [Tech stack](#tech-stack) ·
[Quick start](#quick-start) · [Configuration](#configuration) ·
[Testing](#testing) · [Project structure](#project-structure) · [API](#api) ·
[Deployment](#deployment) · [Contributing](#contributing)

## Architecture

![Kamyaabi system architecture: the browser reaches the SSR server and the Spring Boot API through Nginx; the API uses PostgreSQL, Cloudinary, Razorpay, Shiprocket and messaging providers](docs/architecture.svg)

- **Pages.** Nginx sends page requests to a small Node server that returns
  server-rendered HTML with SEO metadata for public pages. The React app then takes
  over in the browser. Private pages get a `noindex` shell.
- **API.** Requests to `/api` go straight to Spring Boot, a layered monolith:
  controller → service → repository.
- **Sign-in.** The browser gets an ID token from Google and the API exchanges it for
  its own two-hour JWT.
- **Payments.** The API creates the Razorpay order, and verifies the payment signature
  before it marks an order as paid.
- **After an order.** Emails, invoices and Shiprocket shipments run after the database
  transaction commits. Shiprocket reports status changes to `/api/webhooks/shiprocket`.
- **Tracing.** Every response carries an `X-Correlation-Id` header that matches the
  backend logs and the `traceId` in error bodies.

The diagram source is [`docs/architecture.json`](docs/architecture.json), rendered with
[Archify](https://github.com/tt-a1i/archify).

## Tech stack

| Area | Main technologies |
|------|-------------------|
| Backend | Java 21, Spring Boot 4.1, Spring Security, Spring Data JPA, Flyway, Caffeine, Maven |
| Frontend | React 18, TypeScript 5.5, Vite 5, MUI 5, Redux Toolkit, React Router 6, Tiptap, Recharts |
| Page rendering | Node 20 server with no framework (`kamyaabi-frontend/server`) |
| Database | PostgreSQL |
| Services | Google Sign-In, Razorpay, Shiprocket, Cloudinary, SendGrid or SMTP, ChatMitra (WhatsApp) |
| Delivery | Docker Compose, Nginx, Let's Encrypt, GitHub Actions |

Exact versions are in [`pom.xml`](kamyaabi-backend/pom.xml) and
[`package.json`](kamyaabi-frontend/package.json).

## Quick start

You need Java 21, Maven 3.9+, Node 20 and PostgreSQL 14+.

**1. Start a database.** Any PostgreSQL works. With Docker:

```bash
docker run -d --name kamyaabi-db -p 5432:5432 -e POSTGRES_DB=kamyaabi -e POSTGRES_PASSWORD=postgres postgres:16
```

**2. Start the backend.** The `dev` profile creates the tables and adds sample products
and an admin user.

```bash
cd kamyaabi-backend
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/kamyaabi
export SPRING_DATASOURCE_USERNAME=postgres
export SPRING_DATASOURCE_PASSWORD=postgres
export SPRING_DATASOURCE_DRIVER_CLASS_NAME=org.postgresql.Driver
export SPRING_JPA_DATABASE_PLATFORM=org.hibernate.dialect.PostgreSQLDialect
mvn spring-boot:run
```

**3. Start the frontend** in a second terminal:

```bash
cd kamyaabi-frontend
npm ci
npm run dev
```

| URL | What it is |
|-----|------------|
| <http://localhost:3000> | Storefront |
| <http://localhost:8080/swagger-ui.html> | API documentation |
| <http://localhost:8080/actuator/health> | Health check |

> **Why not H2?** Without the `SPRING_*` variables the backend starts on an in-memory H2
> database, but the product list, search and category endpoints return HTTP 500. Their
> queries use PostgreSQL-only SQL (`DISTINCT ON`).

Google sign-in, payments, image uploads, email and shipping need real credentials; see
[Configuration](#configuration). On localhost the login page also shows development-only
buttons that sign in without Google. The backend accepts them only in the `dev` or `local`
profile.

### Run with Docker Compose

`docker compose up --build` builds both images and runs them with the `prod` profile. It
does not include a database, so first copy `.env.example` to `.env` and set at least
`DATABASE_*` to a PostgreSQL server the containers can reach, `JWT_SECRET`, `CLOUDINARY_*`
and `VITE_GOOGLE_CLIENT_ID`.

## Configuration

Configuration comes from environment variables. [`.env.example`](.env.example) is the
documented template. Never commit a filled-in `.env`.

**Set these in production:**

| Variables | Purpose |
|-----------|---------|
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | PostgreSQL connection (JDBC URL) |
| `JWT_SECRET` | Token signing key, at least 32 bytes. Always set your own: the Compose files fall back to a public placeholder |
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | Google sign-in |
| `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | Payments |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | Image hosting |
| `CORS_ALLOWED_ORIGINS` | Comma-separated site origins |
| `VITE_GOOGLE_CLIENT_ID` | Same Google client ID, built into the frontend |

**Optional groups:**

| Variables | Purpose |
|-----------|---------|
| `SENDGRID_API_KEY` or `SMTP_*`, `EMAIL_*` | Order emails |
| `DEVELOPER_EMAILS` | Who receives alerts for unhandled errors |
| `SHIPROCKET_*` | Shipments, tracking and delivery estimates |
| `CHATMITRA_*` | WhatsApp OTP. Also needs an approved WhatsApp template and the switch in Admin → Settings |
| `INVOICE_*` | Company details, tax label and storage folder for PDF invoices |
| `VITE_*` | Brand domain, support contacts, social links, analytics ID |

Good to know:

- `VITE_*` values are compiled into the public JavaScript. Never put secrets in them, and
  rebuild the frontend image after changing one.
- Order notifications go to every active user with the `ADMIN` role, not to an address in
  `.env`.
- Invoices are written to `INVOICE_STORAGE_DIRECTORY` (`/app/invoices`). The Compose files
  do not mount that folder, so add a volume to keep PDFs when containers are recreated.

## Testing

```bash
cd kamyaabi-backend
mvn clean verify
```

Runs the JUnit suite and fails if line coverage drops below 80%. The report is written to
`target/site/jacoco/index.html`.

```bash
cd kamyaabi-frontend
npm run lint
npm test
npm run build
```

`npm test` covers the page-rendering server. `npm run build` also type-checks the app and
fails on unused variables and imports. To try the production server locally, run
`PORT=4173 npm run preview` after a build, with the backend running.

## Project structure

```
kamyaabi.in/
├── kamyaabi-backend/          Spring Boot API
│   ├── src/main/java/com/kamyaabi/
│   │   ├── controller/        REST endpoints
│   │   ├── service/           Business logic (impl/, shiprocket/, whatsapp/)
│   │   ├── repository/        Database queries
│   │   ├── entity/  dto/  mapper/
│   │   ├── security/          JWT, Google OAuth, access rules
│   │   ├── email/  invoice/  event/
│   │   └── config/  exception/  validation/  util/
│   ├── src/main/resources/    Profile settings and db/migration (Flyway)
│   └── src/test/              JUnit tests
├── kamyaabi-frontend/         React app
│   ├── server/                Page-rendering server and its tests
│   └── src/
│       ├── pages/             One component per route (admin/ for the panel)
│       ├── components/        Shared UI grouped by area
│       ├── features/  store/  Redux state
│       ├── api/               One client module per backend resource
│       └── hooks/  routes/  config/  theme/  styles/  types/  utils/
├── nginx/                     Nginx configuration
├── docs/                      User guide, deployment guide, diagram
├── docker-compose.yml         Builds from source
├── docker-compose.prod.yml    Runs published images
├── deploy.sh                  Updates the containers on the server
└── setup-vm-ssl.sh            One-time server setup: Nginx and SSL
```

## API

Interactive documentation is at `/swagger-ui.html` on a running backend. Send
`Authorization: Bearer <token>` where sign-in is required.

| Path | Purpose | Access |
|------|---------|--------|
| `/api/auth` | Google sign-in, WhatsApp OTP, current user | Public |
| `/api/products`, `/api/categories`, `/api/product-tags` | Catalog, search, FAQs, reviews | Public; signed-in users can write reviews |
| `/api/blog`, `/api/hero-banners`, `/api/gallery`, `/api/settings/public` | Site content | Public |
| `/api/shipping`, `/api/delivery` | Tracking, pincode checks, delivery estimates | Public, except the saved estimate |
| `/api/cart`, `/api/wishlist`, `/api/addresses`, `/api/profile` | Customer account | Signed in |
| `/api/coupons`, `/api/orders`, `/api/payments` | Checkout, orders, invoices | Signed in |
| `/api/admin/**` | Admin panel | `ADMIN` role |
| `/sitemap.xml`, `/robots.txt` | Search engines | Public |

Examples:

```bash
# Search products
curl "http://localhost:8080/api/products/search?keyword=almond&page=0&size=12"

# Sign in with a Google ID token
curl -X POST http://localhost:8080/api/auth/google \
  -H "Content-Type: application/json" \
  -d '{"idToken":"<google-id-token>"}'

# Add to cart
curl -X POST http://localhost:8080/api/cart/items \
  -H "Authorization: Bearer $JWT" -H "Content-Type: application/json" \
  -d '{"productId":1,"quantity":2}'
```

Successful JSON responses are wrapped as `{ "success": true, "message": "…", "data": … }`.
Errors look like this:

```json
{
  "timestamp": "2026-11-11T10:30:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Cart is empty",
  "path": "/api/orders",
  "traceId": "<correlation id>"
}
```

Validation errors also include `fieldErrors`.

## Deployment

**Every push to `master` deploys to production.** GitHub Actions tests both apps, publishes
the Docker images, then runs `deploy.sh` on the server over SSH. Pull requests are built
and tested but never deployed.

See [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) for the pipeline, required secrets and server
setup.

## Contributing

1. Branch from `master` as `feat/<name>`, `fix/<name>` or `chore/<name>`.
2. Follow the coding rules and keep the specs current:
   [backend rules](kamyaabi-backend/claude.md) and [spec](kamyaabi-backend/project_specs.md),
   [frontend rules](kamyaabi-frontend/CLAUDE.md) and [spec](kamyaabi-frontend/project_specs.md).
3. Run everything under [Testing](#testing).
4. Use [Conventional Commits](https://www.conventionalcommits.org/) (`feat:`, `fix:`, `docs:` …).
5. Open a pull request against `master`. Update [`docs/USER_GUIDE.md`](docs/USER_GUIDE.md)
   when something users see changes.

## License

Proprietary. All rights reserved. No use, redistribution or sublicensing without written
permission. Contact support@kamyaabi.in.
