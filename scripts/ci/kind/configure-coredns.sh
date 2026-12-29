#!/usr/bin/env bash
# Resolve *.activiti.test inside the cluster to the Traefik service, so pods reach preview hosts without public DNS.

set -euo pipefail

TRAEFIK_SERVICE="traefik.traefik.svc.cluster.local"

if [[ "$(kubectl config current-context)" != "kind-activiti" ]]; then
  echo "Refusing to modify CoreDNS: current context is not kind-activiti" >&2
  exit 1
fi

rewrite_rule="    rewrite stop name regex (.*)\.activiti\.test\. ${TRAEFIK_SERVICE} answer auto"

corefile="$(kubectl -n kube-system get configmap coredns -o go-template='{{index .data "Corefile"}}')"

updated="$(printf '%s\n' "${corefile}" | RULE="${rewrite_rule}" awk '
  !done && /^[[:space:]]*kubernetes / { print ENVIRON["RULE"]; done = 1 }
  { print }
  END { if (!done) exit 1 }
')"

kubectl -n kube-system create configmap coredns --from-literal=Corefile="${updated}" --dry-run=client -o yaml \
  | kubectl apply -f -
kubectl -n kube-system rollout restart deployment/coredns
kubectl -n kube-system rollout status deployment/coredns --timeout=120s
