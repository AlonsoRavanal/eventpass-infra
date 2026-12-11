#!/usr/bin/env bash
set -euo pipefail

SERVICE="${1:-eventos}"
REPLICAS="${2:-2}"

docker service scale "eventpass_${SERVICE}=${REPLICAS}"

docker service ps "eventpass_${SERVICE}"
docker stack services eventpass