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
[[ ! -e $archive && ! -L $archive && ! -e $archive.sha256 && ! -L $archive.sha256 ]] ||
    fail 'A backup with this timestamp already exists.'
partial_archive=$(mktemp "$backup_directory/.lifeos-XXXXXXXX.part")
trap 'rm -f -- "$partial_archive" "$partial_archive.sha256"' EXIT

"${backup_compose[@]}" exec -T postgres pg_dump --format=custom --username=lifeos lifeos > "$partial_archive"
# Decode every data block without executing the generated SQL.
"${backup_compose[@]}" exec -T postgres pg_restore --file=/dev/null < "$partial_archive"
digest=$(sha256sum < "$partial_archive")
printf '%s  %s\n' "${digest%% *}" "${archive##*/}" > "$partial_archive.sha256"
mv -T -- "$partial_archive.sha256" "$archive.sha256"
mv -T -- "$partial_archive" "$archive"
cd -- "$backup_directory"
sha256sum --check --status "${archive##*/}.sha256" || fail 'Backup checksum verification failed.'
printf 'LifeOS backup saved and checksum verified at %s\n' "$archive"
