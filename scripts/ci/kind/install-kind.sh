#!/usr/bin/env bash
# Install the pinned kind binary after verifying its SHA-256 checksum.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=versions.env
source "${SCRIPT_DIR}/versions.env"
INSTALL_DIR="${KIND_INSTALL_DIR:-${RUNNER_TEMP:-/tmp}/bin}"

mkdir -p "${INSTALL_DIR}"
curl --fail --silent --show-error --location \
  --output "${INSTALL_DIR}/kind" \
  "https://github.com/kubernetes-sigs/kind/releases/download/${KIND_VERSION}/kind-linux-amd64"
echo "${KIND_SHA256}  ${INSTALL_DIR}/kind" | sha256sum --check --status
chmod +x "${INSTALL_DIR}/kind"

if [[ -n "${GITHUB_PATH:-}" ]]; then
  echo "${INSTALL_DIR}" >> "${GITHUB_PATH}"
fi

"${INSTALL_DIR}/kind" version
