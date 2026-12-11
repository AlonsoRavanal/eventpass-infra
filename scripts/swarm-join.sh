#!/usr/bin/env bash
set -euo pipefail

MANAGER_IP="${1:?Uso: bash scripts/swarm-join.sh IP_PRIVADA_MANAGER}"

read -rsp "Token del worker: " SWARM_TOKEN
echo

docker swarm join --token "$SWARM_TOKEN" "${MANAGER_IP}:2377"

unset SWARM_TOKEN