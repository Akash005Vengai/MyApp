#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/deploy-common.sh"
require_deployment_environment

scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
https="https://$domain"
http="http://$domain"

for service in gateway backend postgres; do
    id=$(compose ps --status running -q "$service")
    [[ -n $id ]] || fail "$service is stopped."
    [[ $(docker inspect --format '{{.State.Health.Status}}' "$id") == healthy ]] || fail "$service is unhealthy."
    case $(docker inspect --format '{{json .HostConfig.PortBindings}}' "$id") in
        null|'{}') ;;
        *) fail "$service has a host port mapping." ;;
    esac
done

for route in / /app /admin; do
    curl -fsS --max-time 12 "$https$route" -o "$scratch/page"
    grep -qi '<title>LifeOS</title>' "$scratch/page" || fail "Expected the LifeOS frontend at $route."
done
curl -fsS --max-time 12 "$https/api/v1/status" -o "$scratch/status"
python3 -c 'import json, sys; assert json.load(sys.stdin)["status"] == "available"' < "$scratch/status"

expect_status() {
    local path=$1 expected=$2
    [[ $(curl -sS --max-time 12 -o /dev/null -w '%{http_code}' "$https$path") == "$expected" ]] ||
        fail "Expected HTTP $expected at $path."
}

expect_status /api/v1/me 401
expect_status /actuator/health 404
expect_status /actuator/env 404
expect_status /api 404
expect_status /assets/lifeos-smoke-missing.js 404

curl -fsS --max-time 12 -D "$scratch/headers" "$https/api/v1/auth/csrf" -o /dev/null
python3 - "$scratch/headers" <<'PY'
from pathlib import Path
import sys

headers = Path(sys.argv[1]).read_text().splitlines()
cookies = [line.lower() for line in headers if line.lower().startswith("set-cookie: lifeos_session=")]
if not cookies or not {"secure", "httponly", "samesite=lax"}.issubset(
    part.strip() for part in cookies[-1].split(";")[1:]
):
    raise SystemExit("Expected Secure, HttpOnly and SameSite=Lax on the LifeOS session cookie")
if not any(line.lower().startswith("strict-transport-security:") for line in headers):
    raise SystemExit("Expected HSTS at the HTTPS edge")
PY
[[ $(curl -sS --max-time 12 -o /dev/null -w '%{http_code} %{redirect_url}' "$http/app") == "308 $https/app" ]] ||
    fail 'HTTP does not redirect to the expected HTTPS URL.'

printf 'LifeOS smoke checks passed at %s. Application containers have no host port mappings.\n' "$https"
