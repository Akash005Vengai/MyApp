#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/deploy-common.sh"

command -v java >/dev/null || fail 'Java 21 is required.'
command -v node >/dev/null || fail 'The pinned Node.js version is required.'
command -v npm >/dev/null || fail 'npm is required.'
[[ $(node --version) == "v$(cat "$project_root/frontend/.nvmrc")" ]] || fail 'Use the Node.js version in frontend/.nvmrc.'
docker info --format '{{.ServerVersion}}' >/dev/null || fail 'Docker is required for PostgreSQL integration tests.'
"$project_root/backend/mvnw" --batch-mode --no-transfer-progress verify
cd "$project_root/frontend"
npm ci
npm audit --audit-level=high
npm test
npm run build
npx --no-install playwright install chromium
npm run test:browser
