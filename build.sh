#!/usr/bin/env bash
# One script: run tests (with the 90% coverage gate), package, build the image,
# and start the stack in the foreground.
#
# Requirements: JDK 25, Docker (Testcontainers needs a running daemon).
# Secrets come from the environment or from a local .env file (see .env.example).
set -euo pipefail
cd "$(dirname "$0")"

if [ -f .env ]; then
  set -a; . ./.env; set +a
fi

for v in JWT_SECRET DB_PASSWORD SUPERADMIN_USERNAME SUPERADMIN_PASSWORD; do
  if [ -z "${!v:-}" ]; then
    echo "Missing required environment variable: $v (see .env.example)" >&2
    exit 1
  fi
done

echo "==> Tests, coverage gate and packaging"
./mvnw -B verify

echo "==> Building container image"
docker compose build

echo "==> Starting stack (Ctrl+C to stop)"
exec docker compose up
