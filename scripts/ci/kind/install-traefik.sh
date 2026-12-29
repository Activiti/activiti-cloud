#!/usr/bin/env bash
# Install Traefik as the ingress controller for the kind cluster.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TRAEFIK_CHART_VERSION="43.4.0"

helm repo add traefik https://traefik.github.io/charts --force-update
helm upgrade --install traefik traefik/traefik \
  --version "${TRAEFIK_CHART_VERSION}" \
  --namespace traefik --create-namespace \
  --values "${SCRIPT_DIR}/traefik-values.yaml" \
  --wait --timeout 5m
