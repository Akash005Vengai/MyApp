#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/deploy-common.sh"

backend_jar="$project_root/backend/target/lifeos-backend-0.1.0-SNAPSHOT.jar"
frontend_index="$project_root/frontend/dist/index.html"
[[ -f "$backend_jar" && -f "$frontend_index" ]] || fail 'Run scripts/verify.sh to build the application first.'
build_hashes=$(sha256sum "$backend_jar" "$frontend_index")
run_dir=$(mktemp -d)
test_database=''
backend_pid=''
cleanup() {
  local status=$?
  if [[ -n "$backend_pid" ]]; then
    kill "$backend_pid" 2>/dev/null || true
    wait "$backend_pid" 2>/dev/null || true
  fi
  if [[ -n "$test_database" ]]; then
    docker stop "$test_database" >/dev/null 2>&1 || true
  fi
  rm -f -- "$run_dir/admin-password"
  if [[ "$status" -eq 0 ]]; then
    rm -f -- "$run_dir/backend.log"
    rmdir -- "$run_dir"
  else
    printf 'Live acceptance log: %s\n' "$run_dir/backend.log" >&2
  fi
}
trap cleanup EXIT

free_port() {
  python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])'
}

umask 077
export POSTGRES_PASSWORD=$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')
export LIFEOS_LIVE_ADMIN_PASSWORD=$(python3 -c 'import secrets; print(secrets.token_urlsafe(24))')
export LIFEOS_BOOTSTRAP_EMAIL=phase35-admin@example.test
export LIFEOS_BOOTSTRAP_PASSWORD_FILE="$run_dir/admin-password"
printf '%s\n' "$LIFEOS_LIVE_ADMIN_PASSWORD" > "$LIFEOS_BOOTSTRAP_PASSWORD_FILE"
test_database=$(docker run --detach --rm --publish 127.0.0.1::5432 --env POSTGRES_PASSWORD \
  --env POSTGRES_DB=lifeos_live --env POSTGRES_USER=lifeos_live postgres:18.7)
test_address=$(docker port "$test_database" 5432/tcp)
for attempt in {1..45}; do
  if docker exec "$test_database" pg_isready -h 127.0.0.1 -U lifeos_live -d lifeos_live >/dev/null 2>&1; then break; fi
  sleep 1
done
docker exec "$test_database" pg_isready -h 127.0.0.1 -U lifeos_live -d lifeos_live >/dev/null

export LIFEOS_PORT=$(free_port)
export LIFEOS_DEV_API_ORIGIN="http://127.0.0.1:$LIFEOS_PORT"
export LIFEOS_LIVE_FRONTEND_PORT=$(free_port)
LIFEOS_DATABASE_URL="jdbc:postgresql://$test_address/lifeos_live" LIFEOS_DATABASE_USER=lifeos_live \
  LIFEOS_DATABASE_PASSWORD="$POSTGRES_PASSWORD" LIFEOS_MANAGEMENT_PORT=0 LIFEOS_SECURE_COOKIE=false \
  LIFEOS_MODULE_PUBLISHER_EMAIL="$LIFEOS_BOOTSTRAP_EMAIL" LIFEOS_ALLOW_SOLO_RELEASE_APPROVAL=true \
  java -jar "$backend_jar" > "$run_dir/backend.log" 2>&1 &
backend_pid=$!

ready=false
for attempt in {1..90}; do
  kill -0 "$backend_pid" || fail 'The isolated backend stopped during startup.'
  if curl --silent --fail --max-time 1 "$LIFEOS_DEV_API_ORIGIN/api/v1/status" >/dev/null; then
    if [[ $(docker exec "$test_database" psql -U lifeos_live -d lifeos_live -tA \
      -c "SELECT EXISTS (SELECT 1 FROM lifeos.users WHERE email = 'phase35-admin@example.test')") == t ]]; then
      ready=true
      break
    fi
  fi
  sleep 1
done
[[ "$ready" == true ]] || fail 'The isolated backend did not finish bootstrap.'
cd "$project_root/frontend"
npx --no-install playwright test --config playwright.live.config.mjs
kill -0 "$backend_pid"
[[ $(sha256sum "$backend_jar" "$frontend_index") == "$build_hashes" ]] || fail 'Application build artifacts changed during acceptance.'
