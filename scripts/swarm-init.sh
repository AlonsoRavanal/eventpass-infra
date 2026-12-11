#!/usr/bin/env bash
set -euo pipefail

MANAGER_IP="${1:?Uso: bash scripts/swarm-init.sh IP_PRIVADA_MANAGER}"

docker swarm init --advertise-addr "$MANAGER_IP"

docker node ls