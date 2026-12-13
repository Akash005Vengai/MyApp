#!/usr/bin/env bash

project_root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
production_env=${LIFEOS_PRODUCTION_ENV:-"$project_root/.env.production"}

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

setting() {
    local key=$1
    if [[ -v $key ]]; then
        printf '%s' "${!key}"
    else
        sed -n "s/^$key=//p" "$production_env"
    fi
}

valid_domain() {
    [[ $1 =~ ^([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$ ]]
}

valid_path() {
    [[ $1 =~ ^(/[a-zA-Z0-9_.-]+)+$ && $1 != *'/../'* && $1 != */.. && $1 != *'/./'* && $1 != */. ]]
}

compose() {
    docker compose --project-name lifeos-prod --env-file "$production_env" --file "$project_root/compose.yaml" "$@"
}

require_deployment_environment() {
    command -v docker >/dev/null || fail 'Docker CLI is unavailable in this session.'
    docker compose version >/dev/null || fail 'Docker Compose is unavailable in this session.'
    local endpoint=${DOCKER_HOST:-}
    if [[ -n ${DOCKER_CONTEXT:-} || -z $endpoint ]]; then
        endpoint=$(docker context inspect --format '{{.Endpoints.docker.Host}}' "$(docker context show)") ||
            fail 'Could not determine the Docker endpoint.'
    fi
    [[ $endpoint == unix:///* ]] || fail 'Deployment requires a local Unix-socket Docker daemon.'
    docker info --format '{{.ServerVersion}}' >/dev/null || fail 'The local Docker daemon is unavailable.'
    command -v curl >/dev/null || fail 'curl is required for the HTTPS smoke check.'
    command -v python3 >/dev/null || fail 'Python 3 is required for the Compose security check.'
    [[ -r $production_env ]] || fail 'Create a production environment file using .env.production.example.'
    domain=$(setting LIFEOS_DOMAIN)
    valid_domain "$domain" || fail 'Set LIFEOS_DOMAIN to the approved LifeOS hostname.'
}
