#!/usr/bin/env bash
set -euo pipefail
source "$(dirname -- "${BASH_SOURCE[0]}")/deploy-common.sh"

if [[ ${1:-} == --acme-only ]]; then
    [[ $# -eq 3 ]] || fail 'Usage: render-nginx-site.sh --acme-only DOMAIN ACME_DIRECTORY'
    valid_domain "$2" && valid_path "$3" || fail 'Expected a DNS hostname and an absolute ACME directory.'
    cat <<ACME_CONFIG
server {
    listen 80;
    listen [::]:80;
    server_name $2;

    location ^~ /.well-known/acme-challenge/ {
        root $3;
        try_files \$uri =404;
    }

    location / {
        return 404;
    }
}
ACME_CONFIG
    exit 0
fi

[[ $# -eq 4 ]] || fail 'Usage: render-nginx-site.sh DOMAIN INGRESS_DIRECTORY CERTIFICATE_DIRECTORY ACME_DIRECTORY'
domain=$1
ingress=$2
certificate=$3
acme=$4
valid_domain "$domain" || fail 'Expected a lowercase DNS hostname.'
for path in "$ingress" "$certificate" "$acme"; do
    valid_path "$path" || fail 'Expected an absolute path without whitespace, quotes or relative components.'
done
[[ ${#ingress} -le 85 ]] || fail 'The Unix socket directory path is too long.'

sed -e "s|@DOMAIN@|$domain|g" \
    -e "s|@INGRESS_DIRECTORY@|$ingress|g" \
    -e "s|@CERTIFICATE_DIRECTORY@|$certificate|g" \
    -e "s|@ACME_DIRECTORY@|$acme|g" \
    "$project_root/infrastructure/proxy/lifeos.nginx.conf.template"
