# Fleet Ledger Backend (Spring Boot 3.3.5 / Java 17)

Commercial Vehicle & Fleet Expense Ledger SaaS backend featuring:
- **Strict Role Separation:** `SUPER_OWNER` (`/api/super-admin/**`), `OWNER` (`/api/owner/**`), and `DRIVER` (`/api/driver/**`) with stateless JWT authentication.
- **Dynamic Subscription & Coupon Engine:** `SUPER_OWNER`-editable plans (`SubscriptionPlan`), global or owner-specific `%` discount coupons (`Coupon`) with validity windows and usage caps, and `OwnerSubscription` tracking (`TRIAL`, `ACTIVE`, `GRACE_PERIOD`, `EXPIRED`, `CANCELLED`).
- **Regional Indian OCR & Voice-to-Expense:** Tess4J + PDFBox OCR with safe fallback and script digit normalization across 11 languages (`eng`, `hin`, `ben`, `mar`, `tel`, `tam`, `guj`, `kan`, `mal`, `pan`, `ori`), plus Hindi/Hinglish spoken number parsing.
- **Real-Time SSE Dashboards:** `SseEmitter` streams for each `OWNER` and the `SUPER_OWNER` platform dashboard.
- **Photo Uploads:** Driver, vehicle, and receipt image uploads stored locally under `uploads/` and served via authenticated `/api/media/**`.
- **Razorpay Webhook Scaffold:** HMAC-SHA256 signature verification endpoint at `POST /api/webhooks/payments`.

## Quick Start

### 1. Start PostgreSQL
```bash
docker run --name fleet-postgres -e POSTGRES_USER=fleet -e POSTGRES_PASSWORD=fleetpass -e POSTGRES_DB=fleetledger -p 5432:5432 -d postgres:16-alpine
```
Or run `docker compose up -d`.

### 2. Install Tesseract Native Library (for OCR)
- **Ubuntu / GitHub Codespaces:** `sudo apt-get update && sudo apt-get install -y tesseract-ocr libtesseract-dev`
- **macOS (Homebrew):** `brew install tesseract`

Place `eng.traineddata` (and any regional `.traineddata` files you need) into `src/main/resources/tessdata/`.

### 3. Run the Application
```bash
mvn spring-boot:run
```

## Default Seeded Data
On first launch, `DataInitializer` seeds:
- **Super Owner:** `superadmin@fleetledger.in` / `Admin@12345` *(change via env vars in production)*
- **Plans:** `TRIAL` (₹0, 14 days), `STARTER` (₹999/mo), `GROWTH` (₹2,499/mo), `PRO` (₹5,999/mo)

## Notes
- Replace `app.jwt.secret` and `app.razorpay.*` properties using environment variables before deploying.
- Razorpay checkout order creation (`/api/owner/billing/checkout`) returns a verified payable amount and pending transaction record ready to connect to Razorpay's `/v1/orders` or `/v1/subscriptions` API once your live/test keys are added.
