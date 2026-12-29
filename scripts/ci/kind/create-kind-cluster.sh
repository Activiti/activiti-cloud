#!/usr/bin/env bash
# Create the single-node kind cluster used by the kind acceptance lane.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

kind create cluster --name activiti --config "${SCRIPT_DIR}/kind-config.yaml" --wait 5m

taint_keys="$(kubectl get nodes -o jsonpath='{range .items[*]}{range .spec.taints[*]}{.key}{"\n"}{end}{end}')"
if [[ "${taint_keys}" == *node-role.kubernetes.io/control-plane* ]]; then
  kubectl taint nodes --all "node-role.kubernetes.io/control-plane:NoSchedule-"
fi
