#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/deploy-common.sh"

mode=${1:---check}
[[ $# -le 1 && ( $mode == --check || $mode == --apply ) ]] || fail 'Usage: deploy.sh [--check|--apply]'
require_deployment_environment
ingress=$(setting LIFEOS_INGRESS_DIRECTORY)
gid=$(setting LIFEOS_NGINX_GID)
tag=$(setting LIFEOS_IMAGE_TAG)
postgres_image=$(setting LIFEOS_POSTGRES_IMAGE)
postgres_volume=$(setting LIFEOS_POSTGRES_VOLUME)
[[ $tag =~ ^[a-z0-9][a-z0-9_.-]{0,63}$ && $tag != latest ]] || fail 'Set a versioned LIFEOS_IMAGE_TAG.'
if [[ -n $postgres_image && $postgres_image != postgres:18.7 ]]; then
    [[ -n $postgres_volume && $postgres_volume != lifeos-prod_postgres-data ]] ||
        fail 'A different PostgreSQL image requires an explicit restore volume separate from the original.'
fi
[[ $gid =~ ^[0-9]+$ && $gid != 0 ]] || fail 'Set the host Nginx worker group ID.'
valid_path "$ingress" && [[ ${#ingress} -le 85 && -d $ingress ]] || fail 'Prepare the private ingress directory.'
case $(stat -c '%u:%g:%a' -- "$ingress") in
    "10001:$gid:750"|"10001:$gid:2750") ;;
    *) fail 'Ingress directory must be owned by UID 10001 and the Nginx worker group, mode 0750 or 2750.' ;;
esac

database_secret=$(setting LIFEOS_DATABASE_SECRET_FILE)
bootstrap_secret=$(setting LIFEOS_BOOTSTRAP_SECRET_FILE)
for secret in "$database_secret" "$bootstrap_secret"; do
    valid_path "$secret" && [[ -f $secret && ! -L $secret ]] || fail 'Prepare both regular secret files outside the repository.'
    [[ $(realpath -- "$secret") != "$project_root/"* ]] || fail 'Store deployment secrets outside the repository.'
    case $(stat -c '%u:%g:%a' -- "$secret") in
        0:10001:440|10001:10001:440) ;;
        *) fail 'Secret files must use group 10001 and mode 0440, with owner root or UID 10001.' ;;
    esac
done
[[ -s $database_secret ]] || fail 'The database secret is empty.'
bootstrap_email=$(setting LIFEOS_BOOTSTRAP_EMAIL)
bootstrap_path=$(setting LIFEOS_BOOTSTRAP_PASSWORD_FILE)
if [[ -n $bootstrap_email || -n $bootstrap_path ]]; then
    [[ -n $bootstrap_email && $bootstrap_path == /run/secrets/bootstrap_password && -s $bootstrap_secret ]] ||
        fail 'Bootstrap requires an email and the mounted bootstrap password file.'
fi

compose config --format json | python3 -c '
import json, sys
config = json.load(sys.stdin)
services = config["services"]
if set(services) != {"gateway", "backend", "postgres"}:
    raise SystemExit("Unexpected production services")
for service in services.values():
    if service.get("ports") or service.get("network_mode") or service.get("privileged"):
        raise SystemExit("Production services must use isolated networking without published host ports")
networks = config["networks"]
if not all(network.get("internal") for network in networks.values()):
    raise SystemExit("Production container networks must be internal")
for name, expected in {"gateway": {"app"}, "backend": {"app", "data"}, "postgres": {"data"}}.items():
    if set(services[name]["networks"]) != expected:
        raise SystemExit("Unexpected production network assignment for " + name)
'

curl -sS --max-time 12 -D - -o /dev/null "https://$domain/" | tr -d '\r' |
    grep -Fxi "X-LifeOS-Edge: $domain" >/dev/null ||
    fail 'The approved LifeOS Nginx vhost and trusted certificate must be active before deployment.'

if [[ $mode == --check ]]; then
    printf '%s\n' 'Deployment prerequisites passed. No services changed.'
    exit 0
fi

command -v flock >/dev/null || fail 'flock is required to serialize deployments.'
exec 9<"$production_env"
flock -n 9 || fail 'Another LifeOS deployment is in progress.'
if [[ -n $(compose ps --status running -q gateway backend) ]]; then
    "$project_root/scripts/health-check.sh"
    printf '%s\n' 'LifeOS is already running. Follow the approved upgrade procedure for a new build.'
    exit 0
fi

"$project_root/scripts/verify.sh"
compose build --pull
if ! compose up -d --wait --wait-timeout 180 || ! "$project_root/scripts/health-check.sh"; then
    compose stop gateway backend || true
    fail 'LifeOS smoke checks failed. The gateway and API were stopped. Database data was retained.'
fi
