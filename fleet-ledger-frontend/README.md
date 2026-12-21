# Fleet Ledger Frontend (React + Vite + Tailwind)

Multi-page responsive frontend for **Fleet Ledger Backend (Spring Boot 3.3.5)** covering **Super Admin**, **Owner**, **Driver (mobile-first)**, **Auth + OTP**, **Anti-Theft & FASTag Rules**, **Trip Dispatch & Management**, **Live Trip Tracking + PDF Summary**, and **Razorpay Billing**.

## Quick Start

```bash
npm install
npm run dev
```

App runs on `http://localhost:5173`.

## Dynamic Backend Base URL

You can change the Spring Boot backend URL at any time right inside the app via:
- The **Backend URL** pill in the Login screen or top navbar
- Or **Settings → Backend Base URL**
- It persists in `localStorage` under `fleet_ledger_base_url` and defaults to `VITE_API_BASE_URL` (or `https://shiny-engine-r7vj9qqx9rggc5466-8080.app.github.dev`).

## Covered Backend APIs

### Auth (Public + OTP)
- `POST /api/auth/login`
- `POST /api/auth/register`
- `POST /api/auth/register/verify`
- `POST /api/auth/otp/send`
- `POST /api/auth/otp/verify`

### Super Admin (`/api/super-admin`)
- `GET /api/super-admin/dashboard/realtime`
- `GET /api/super-admin/stream/realtime` (SSE)
- `GET /api/super-admin/settings/otp-channel`
- `PUT /api/super-admin/settings/otp-channel`
- `GET /api/super-admin/owners`
- `GET /api/super-admin/drivers`
- `GET /api/super-admin/plans`
- `POST /api/super-admin/plans`
- `PUT /api/super-admin/plans/{planId}`
- `GET /api/super-admin/coupons`
- `POST /api/super-admin/coupons`
- `PUT /api/super-admin/coupons/{couponId}/toggle`
- `POST /api/super-admin/subscriptions/grant`
- `PUT /api/super-admin/subscriptions/{ownerId}/extend`
- `PUT /api/super-admin/subscriptions/{ownerId}/cancel`

### Owner (`/api/owner`)
- `GET /api/owner/dashboard/realtime`
- `GET /api/owner/stream/realtime` (SSE)
- `GET /api/owner/expenses/pending-review`
- `POST /api/owner/expenses/{expenseId}/review` (`APPROVE`, `SNAP_TO_OCR`, `REJECT`)
- `GET /api/owner/vehicles`
- `POST /api/owner/vehicles`
- `POST /api/owner/vehicles/{vehicleId}/photo`
- `POST /api/owner/vehicles/{vehicleId}/fastag-recharge`
- `GET /api/owner/drivers`
- `POST /api/owner/trips`
- `GET /api/owner/trips/{tripId}`
- `GET /api/owner/trips/{tripId}/expenses`
- `GET /api/owner/trips/{tripId}/location`
- `GET /api/owner/trips/{tripId}/summary.pdf`
- `GET /api/owner/settings/anti-theft`
- `PUT /api/owner/settings/anti-theft`
- `GET /api/owner/billing/plans`
- `GET /api/owner/billing/subscription`
- `POST /api/owner/billing/apply-coupon`
- `POST /api/owner/billing/checkout`
- `POST /api/owner/billing/verify`
- `GET /api/media/{folder}/{filename}`

### Driver (`/api/driver`)
- `GET /api/driver/profile`
- `POST /api/driver/profile/photo`
- `GET /api/driver/trips/active`
- `GET /api/driver/trips/{tripId}/expenses`
- `POST /api/driver/location`
- `POST /api/driver/location/batch`
- `POST /api/driver/expenses/voice`
- `POST /api/driver/receipts/scan`
- `POST /api/driver/expenses/confirm`
- `POST /api/driver/expenses`
- `PUT /api/driver/trips/{tripId}/complete`
