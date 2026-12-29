#!/usr/bin/env bash
# Writes a Helm values file with a random RabbitMQ user and password for the kind cluster
# that runs inside a single GitHub Actions job. The password is only used by that disposable
# RabbitMQ instance and is regenerated on every run, so it is never stored or reused.
# It is masked in Actions logs, and the file is readable only by the current user.

set -euo pipefail

OUTPUT_FILE="${1:-${RUNNER_TEMP:-/tmp}/rabbitmq-credentials.yaml}"
RABBITMQ_USERNAME="activiti"
RABBITMQ_PASSWORD="$(openssl rand -hex 24)"

if [[ -n "${GITHUB_ACTIONS:-}" ]]; then
  echo "::add-mask::${RABBITMQ_PASSWORD}"
fi

umask 077
cat > "${OUTPUT_FILE}" <<EOF
rabbitmq:
  auth:
    username: ${RABBITMQ_USERNAME}
    password: ${RABBITMQ_PASSWORD}
global:
  rabbitmq:
    username: ${RABBITMQ_USERNAME}
    password: ${RABBITMQ_PASSWORD}
EOF

echo "Wrote RabbitMQ credentials values to ${OUTPUT_FILE}"
