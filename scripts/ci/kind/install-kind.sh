#!/usr/bin/env bash
# Install the pinned kind binary after verifying its SHA-256 checksum.

set -euo pipefail

KIND_VERSION="v0.33.0"
KIND_SHA256="aee6151561422756b764a4ae28e7f44cda5af5a9eead3cc9985112b1de8d8e0d"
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
