#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

: "${DB_ROOT_PASSWORD:?Falta DB_ROOT_PASSWORD}"
: "${DB_USER:?Falta DB_USER}"
: "${DB_PASSWORD:?Falta DB_PASSWORD}"
: "${EVENTPASS_JWT_SECRET:?Falta EVENTPASS_JWT_SECRET}"

export DB_ROOT_PASSWORD DB_USER DB_PASSWORD
export EVENTPASS_JWT_SECRET
export AWS_REGION="${AWS_REGION:-us-east-1}"
export ORDENES_SQS_QUEUE_URL="${ORDENES_SQS_QUEUE_URL:-}"

if [ "${#EVENTPASS_JWT_SECRET}" -lt 32 ]; then
    echo "El secreto JWT es demasiado corto."
    exit 1
fi

docker stack config -c docker-stack.yml > /dev/null

docker stack deploy \
    --resolve-image never \
    -c docker-stack.yml eventpass

docker stack services eventpass
docker stack ps eventpass