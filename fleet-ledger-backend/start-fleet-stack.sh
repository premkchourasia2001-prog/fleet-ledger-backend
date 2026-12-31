#!/usr/bin/env bash
set -euo pipefail

BACKEND_DIR="/workspaces/fleet-ledger-backend/fleet-ledger-backend"
PROPS_FILE="${BACKEND_DIR}/src/main/resources/application.properties"

if [ ! -f "$PROPS_FILE" ]; then
  echo "Missing application.properties at: $PROPS_FILE" >&2
  exit 1
fi

prop() {
  local key="$1"
  local fallback="$2"
  local line val
  line="$(grep -E "^[[:space:]]*${key}[[:space:]]*=" "$PROPS_FILE" | tail -n 1 || true)"
  if [ -z "$line" ]; then
    printf '%s' "$fallback"
    return
  fi
  val="${line#*=}"
  val="$(printf '%s' "$val" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' -e 's/\r$//')"
  while [[ "$val" =~ \$\{([A-Za-z0-9_]+):-([^}]*)\} ]]; do
    local name="${BASH_REMATCH[1]}"
    local def="${BASH_REMATCH[2]}"
    local resolved="${!name:-$def}"
    val="${val//${BASH_REMATCH[0]}/$resolved}"
  done
  while [[ "$val" =~ \$\{([A-Za-z0-9_]+):([^}]*)\} ]]; do
    :
  done
  while [[ "$val" =~ \$\{([A-Za-z0-9_]+)\} ]]; do
    local name="${BASH_REMATCH[1]}"
    local resolved="${!name:-}"
    val="${val//${BASH_REMATCH[0]}/$resolved}"
  done
  printf '%s' "$val"
}

BACKEND_PORT="$(prop "server.port" "8080")"
DB_URL="$(prop "spring.datasource.url" "jdbc:postgresql://localhost:5432/fleetledger")"
DB_USERNAME="$(prop "spring.datasource.username" "fleet")"
DB_PASSWORD="$(prop "spring.datasource.password" "fleetpass")"
JPA_DDL_AUTO="$(prop "spring.jpa.hibernate.ddl-auto" "update")"
OCR_URL="$(prop "app.ocr.service-url" "http://127.0.0.1:8001")"
JWT_SECRET="$(prop "app.jwt.secret" "ChangeThisToAVeryLongSecureRandomSecretKeyForFleetLedgerProd2026!")"
CORS_ORIGINS="$(prop "app.cors.allowed-origins" "https://literate-umbrella-gxwg9jjp956pc6xv-5173.app.github.dev/,http://localhost:5173,http://localhost:3000,capacitor://localhost,http://localhost")"
SUPER_OWNER_EMAIL="$(prop "app.seed.super-owner.email" "premkumarchourasia2005@gmail.com")"
SUPER_OWNER_PASSWORD="$(prop "app.seed.super-owner.password" "Admin@12345")"

OCR_PORT="$(printf '%s' "$OCR_URL" | sed -nE 's|^https?://[^:/]+:([0-9]+).*|\1|p')"
OCR_PORT="${OCR_PORT:-8001}"

DB_HOST="$(printf '%s' "$DB_URL" | sed -nE 's|^jdbc:postgresql://([^:/]+).*|\1|p')"
DB_HOST="${DB_HOST:-localhost}"
DB_PORT="$(printf '%s' "$DB_URL" | sed -nE 's|^jdbc:postgresql://[^:/]+:([0-9]+).*|\1|p')"
DB_PORT="${DB_PORT:-5432}"
DB_NAME="$(printf '%s' "$DB_URL" | sed -nE 's|^jdbc:postgresql://[^/]+/([^?]+).*|\1|p')"
DB_NAME="${DB_NAME:-fleetledger}"

POSTGRES_CONTAINER="fleet-postgres"
OCR_CONTAINER="fleet-ocr"
PGADMIN_CONTAINER="fleet-pgadmin"
PGADMIN_VOLUME="fleet_pgadmin_data"
PGADMIN_PORT="5050"
PGADMIN_EMAIL="admin@fleetledger.com"
PGADMIN_PASSWORD="Admin@12345"

BACKEND_LOG="/tmp/fleet-backend.log"
BACKEND_PID_FILE="/tmp/fleet-backend.pid"

kill_port() {
  local port="$1"
  local label="$2"
  echo "Freeing port ${port} (${label})..."

  if command -v fuser >/dev/null 2>&1; then
    fuser -k "${port}/tcp" 2>/dev/null || true
  fi

  local pids=""
  if command -v lsof >/dev/null 2>&1; then
    pids="$(lsof -tiTCP:"${port}" -sTCP:LISTEN 2>/dev/null || true)"
  fi
  if [ -z "$pids" ] && command -v ss >/dev/null 2>&1; then
    pids="$(ss -tlnp "sport = :${port}" 2>/dev/null | sed -n 's/.*pid=\([0-9]\+\).*/\1/p' | sort -u || true)"
  fi

  if [ -n "$pids" ]; then
    echo "Killing PID(s) on port ${port}: ${pids}"
    kill -TERM $pids 2>/dev/null || true
    sleep 1
    kill -KILL $pids 2>/dev/null || true
  fi
}

# 1. Kill processes holding required ports
kill_port "$BACKEND_PORT" "Spring Boot Backend"
kill_port "$PGADMIN_PORT" "pgAdmin UI"
kill_port "$DB_PORT" "PostgreSQL"
if [ "${START_OCR:-false}" = "true" ]; then
  kill_port "$OCR_PORT" "OCR Service"
fi

if [ -f "$BACKEND_PID_FILE" ]; then
  OLD_PID="$(cat "$BACKEND_PID_FILE" 2>/dev/null || true)"
  if [ -n "$OLD_PID" ] && kill -0 "$OLD_PID" 2>/dev/null; then
    kill -TERM "$OLD_PID" 2>/dev/null || true
    sleep 1
    kill -KILL "$OLD_PID" 2>/dev/null || true
  fi
  rm -f "$BACKEND_PID_FILE"
fi

cd "$BACKEND_DIR"

# 2. Start PostgreSQL via Docker Compose
docker compose up -d

until docker exec "$POSTGRES_CONTAINER" pg_isready -U "$DB_USERNAME" -d "$DB_NAME" >/dev/null 2>&1; do
  echo "Waiting for ${POSTGRES_CONTAINER} on ${DB_HOST}:${DB_PORT}..."
  sleep 1
done
echo "PostgreSQL ready on ${DB_HOST}:${DB_PORT}/${DB_NAME}"

# Ensure coupon_redemptions unique constraint exists (idempotent)
docker exec -i "$POSTGRES_CONTAINER" psql -U "$DB_USERNAME" -d "$DB_NAME" <<'SQL' >/dev/null 2>&1 || true
CREATE TABLE IF NOT EXISTS coupon_redemptions (
    id BIGSERIAL PRIMARY KEY,
    coupon_id BIGINT NOT NULL REFERENCES coupons(id) ON DELETE CASCADE,
    coupon_code VARCHAR(64) NOT NULL,
    owner_id BIGINT NOT NULL,
    order_id VARCHAR(120) NOT NULL,
    redeemed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
DELETE FROM coupon_redemptions a
USING coupon_redemptions b
WHERE a.id > b.id
  AND a.coupon_id = b.coupon_id
  AND a.owner_id = b.owner_id;
ALTER TABLE coupon_redemptions
  DROP CONSTRAINT IF EXISTS uq_coupon_redemption_owner;
ALTER TABLE coupon_redemptions
  ADD CONSTRAINT uq_coupon_redemption_owner UNIQUE (coupon_id, owner_id);
SQL

# 3. Optional HTTP OCR container (disabled by default; jitesoft/tesseract-ocr is CLI-only)
docker rm -f "$OCR_CONTAINER" 2>/dev/null || true
if [ "${START_OCR:-false}" = "true" ] && [ -n "${OCR_IMAGE:-}" ]; then
  docker run -d \
    --name "$OCR_CONTAINER" \
    --restart unless-stopped \
    -p "${OCR_PORT}:8000" \
    "$OCR_IMAGE"
  echo "OCR container ready on 127.0.0.1:${OCR_PORT}"
fi

# 4. Start pgAdmin 4 UI on port 5050 (valid email + persistent volume)
docker rm -f "$PGADMIN_CONTAINER" 2>/dev/null || true
docker volume create "$PGADMIN_VOLUME" >/dev/null
PG_NET="$(docker inspect -f '{{range $k,$v := .NetworkSettings.Networks}}{{$k}}{{end}}' "$POSTGRES_CONTAINER")"

docker run -d \
  --name "$PGADMIN_CONTAINER" \
  --restart unless-stopped \
  --network "$PG_NET" \
  -p "${PGADMIN_PORT}:80" \
  -v "${PGADMIN_VOLUME}:/var/lib/pgadmin" \
  -e PGADMIN_DEFAULT_EMAIL="$PGADMIN_EMAIL" \
  -e PGADMIN_DEFAULT_PASSWORD="$PGADMIN_PASSWORD" \
  -e PGADMIN_CONFIG_SERVER_MODE="True" \
  dpage/pgadmin4:latest
echo "pgAdmin UI ready on http://127.0.0.1:${PGADMIN_PORT} (${PGADMIN_EMAIL})"

# 5. Export runtime overrides from application.properties and start Spring Boot
set +H
export DB_URL DB_USERNAME DB_PASSWORD JPA_DDL_AUTO
export APP_OCR_SERVICE_URL="$OCR_URL"
export JWT_SECRET CORS_ORIGINS SUPER_OWNER_EMAIL SUPER_OWNER_PASSWORD

: > "$BACKEND_LOG"
nohup mvn -e -DskipTests clean package spring-boot:run \
  -Dspring-boot.run.arguments="--server.port=${BACKEND_PORT} --logging.level.com.fleetledger.security=INFO" \
  > "$BACKEND_LOG" 2>&1 &
BACKEND_PID=$!
echo "$BACKEND_PID" > "$BACKEND_PID_FILE"

echo "Starting backend (PID ${BACKEND_PID})..."
for _ in $(seq 1 90); do
  if grep -q "Started .*Application" "$BACKEND_LOG" 2>/dev/null; then
    echo "Backend UP on http://127.0.0.1:${BACKEND_PORT}"
    break
  fi
  if ! kill -0 "$BACKEND_PID" 2>/dev/null; then
    echo "Backend failed to start. Last 60 lines:"
    tail -n 60 "$BACKEND_LOG"
    exit 1
  fi
  sleep 1
done

docker ps --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
