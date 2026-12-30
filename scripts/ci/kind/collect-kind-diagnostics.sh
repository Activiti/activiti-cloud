#!/usr/bin/env bash
# Collect pod status, events, and log tails from the kind cluster for failed-run artifacts. Never fails.

set -uo pipefail

OUTPUT_DIR="kind-diagnostics"

mkdir -p "${OUTPUT_DIR}/logs"

kubectl get nodes,pods,svc,ingress,pvc -A -o wide > "${OUTPUT_DIR}/resources.txt" 2>&1
kubectl get events -A --sort-by=.lastTimestamp > "${OUTPUT_DIR}/events.txt" 2>&1

kubectl get pods -A -o jsonpath='{range .items[*]}{.metadata.namespace} {.metadata.name}{"\n"}{end}' 2>/dev/null |
  while read -r namespace pod; do
    kubectl logs -n "${namespace}" "${pod}" --all-containers=true --prefix --tail=200 \
      > "${OUTPUT_DIR}/logs/${namespace}_${pod}.log" 2>&1
  done

exit 0
