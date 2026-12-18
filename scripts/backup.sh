#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/deploy-common.sh"

[[ $# -ge 1 && $# -le 2 ]] || fail 'Usage: backup.sh BACKUP_DIRECTORY [COMPOSE_PROJECT]'
backup_directory=$1
compose_project=${2:-lifeos-prod}
[[ $compose_project =~ ^[a-z0-9][a-z0-9_-]*$ ]] || fail 'Invalid Compose project name.'
[[ -r $production_env ]] || fail 'The Compose environment file is unavailable.'
valid_path "$backup_directory" && [[ -d $backup_directory && ! -L $backup_directory ]] ||
    fail 'Provide a private backup directory with an absolute path.'
backup_directory=$(realpath -- "$backup_directory")
[[ $backup_directory != "$project_root" && $backup_directory != "$project_root/"* ]] ||
    fail 'Store backup archives outside the repository.'
[[ $(stat -c '%u:%a' -- "$backup_directory") == "$(id -u):700" ]] ||
    fail 'The backup directory must belong to the current account and have mode 0700.'

umask 077
exec 9>"$backup_directory/.backup.lock"
flock -n 9 || fail 'A LifeOS backup is already running.'

backup_compose=(docker compose --project-name "$compose_project" --env-file "$production_env" --file "$project_root/compose.yaml")
archive="$backup_directory/lifeos-$(date -u +%Y%m%dT%H%M%SZ).dump"
[[ ! -e $archive && ! -L $archive ]] || fail 'A backup with this timestamp already exists.'
partial_archive=$(mktemp "$backup_directory/.lifeos-XXXXXXXX.part")
trap 'rm -f -- "$partial_archive"' EXIT

"${backup_compose[@]}" exec -T postgres pg_dump --format=custom --username=lifeos lifeos > "$partial_archive"
"${backup_compose[@]}" exec -T postgres pg_restore --list < "$partial_archive" >/dev/null
mv -T -- "$partial_archive" "$archive"
printf 'LifeOS backup saved to %s\n' "$archive"
