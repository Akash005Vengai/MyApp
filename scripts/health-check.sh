#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/deploy-common.sh"
if [[ $# -eq 0 ]]; then
    require_deployment_environment
    for service in gateway backend postgres; do
        id=$(compose ps --status running -q "$service")
        [[ -n $id ]] || fail "$service is stopped."
        [[ $(docker inspect --format '{{.State.Health.Status}}' "$id") == healthy ]] || fail "$service is unhealthy."
        case $(docker inspect --format '{{json .HostConfig.PortBindings}}' "$id") in
            null|'{}') ;;
            *) fail "$service has a host port mapping." ;;
        esac
    done
    printf '%s\n' 'LifeOS containers are healthy with no host port mappings.'
elif [[ $# -eq 2 && $1 == --public ]]; then
    domain=$2
    valid_domain "$domain" || fail 'Expected a lowercase DNS hostname.'
else
    fail 'Usage: health-check.sh [--public DOMAIN]'
fi

scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
https="https://$domain"
http="http://$domain"

expect_status() {
    local path=$1 expected=$2 actual
    shift 2
    actual=$(curl -q -sS --max-time 12 -o "$scratch/body" -w '%{http_code}' "$@" "$https$path")
    [[ $actual == "$expected" ]] || fail "Expected HTTP $expected at $path, received $actual."
}

for route in / /app /admin; do
    expect_status "$route" 200
    grep -qi '<title>LifeOS</title>' "$scratch/body" || fail "Expected the LifeOS frontend at $route."
done
expect_status /api/v1/status 200
python3 -c 'import json, sys
if json.load(sys.stdin).get("status") != "available":
    sys.exit("LifeOS API is unavailable")' < "$scratch/body"

expect_status /api/v1/me 401
expect_status /actuator/health 404
expect_status /actuator/env 404
expect_status /api 404
expect_status /assets/lifeos-smoke-missing.js 404

expect_status /api/v1/auth/csrf 200 -D "$scratch/headers"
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
[[ $(curl -q -sS --max-time 12 -o /dev/null -w '%{http_code} %{redirect_url}' "$http/app") == "308 $https/app" ]] ||
    fail 'HTTP does not redirect to the expected HTTPS URL.'

printf 'LifeOS HTTP and HTTPS checks passed at %s.\n' "$https"

if [[ ${1:-} == --public ]]; then
    python3 - "$domain" <<'PY'
import socket
import sys

# A working direct HTTPS connection on each address distinguishes a blocked
# service from an unreachable address family or a proxy-only network.
for family, kind, protocol, _, address in socket.getaddrinfo(sys.argv[1], 443, type=socket.SOCK_STREAM):
    with socket.socket(family, kind, protocol) as probe:
        probe.settimeout(5)
        try:
            probe.connect(address)
        except OSError as error:
            sys.exit(f"Direct connection to {address[0]} on 443 failed ({error}). Port check inconclusive.")
    for port in (5432, 8090, 9090):
        with socket.socket(family, kind, protocol) as probe:
            probe.settimeout(4)
            try:
                probe.connect((address[0], port, *address[2:]))
            except (ConnectionRefusedError, socket.timeout):
                continue
            except OSError as error:
                sys.exit(f"Could not verify port {port} on {address[0]} ({error}).")
            sys.exit(f"Unexpected direct connection to {address[0]} on port {port}.")
print("Ports 5432, 8090 and 9090 did not accept connections from this network.")
PY
fi
