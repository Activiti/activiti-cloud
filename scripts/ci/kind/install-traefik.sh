#!/usr/bin/env bash
# Install Traefik as the ingress controller for the kind cluster.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=versions.env
source "${SCRIPT_DIR}/versions.env"

if [[ "$(uname -s)-$(uname -m)" != "Linux-x86_64" ]]; then
  echo "Unsupported platform $(uname -s)-$(uname -m); only Linux-x86_64 is pinned" >&2
  exit 1
fi

HELM_DIR="${RUNNER_TEMP:-/tmp}/helm-${TRAEFIK_HELM_VERSION}"
HELM="${HELM_DIR}/linux-amd64/helm"
if [[ ! -x "${HELM}" ]]; then
  mkdir -p "${HELM_DIR}"
  curl -sSfL -o "${HELM_DIR}/helm.tar.gz" \
    "https://get.helm.sh/helm-${TRAEFIK_HELM_VERSION}-linux-amd64.tar.gz"
  echo "${TRAEFIK_HELM_LINUX_AMD64_SHA256}  ${HELM_DIR}/helm.tar.gz" | sha256sum -c -
  tar -xzf "${HELM_DIR}/helm.tar.gz" -C "${HELM_DIR}"
fi

"${HELM}" repo add traefik https://traefik.github.io/charts --force-update
"${HELM}" upgrade --install traefik traefik/traefik \
  --version "${TRAEFIK_CHART_VERSION}" \
  --namespace traefik --create-namespace \
  --values "${SCRIPT_DIR}/traefik-values.yaml" \
  --wait --timeout 5m
