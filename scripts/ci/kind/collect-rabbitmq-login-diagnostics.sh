#!/usr/bin/env bash
# Reports RabbitMQ login state for the runtime bundle without printing any credential values. Never fails.

set -uo pipefail

NAMESPACE="${PREVIEW_NAME:?PREVIEW_NAME is required}"
RB_DEPLOY="${NAMESPACE}-runtime-bundle"
OUTPUT_FILE="kind-diagnostics/rabbitmq-login.txt"

mkdir -p kind-diagnostics
: > "${OUTPUT_FILE}"

report() {
  echo "$*" | tee -a "${OUTPUT_FILE}"
}

env_info() {
  local name="$1"
  local present secret
  present=$(kubectl get deploy -n "${NAMESPACE}" "${RB_DEPLOY}" \
    -o jsonpath="{.spec.template.spec.containers[0].env[?(@.name==\"${name}\")].name}" 2>/dev/null)
  secret=$(kubectl get deploy -n "${NAMESPACE}" "${RB_DEPLOY}" \
    -o jsonpath="{.spec.template.spec.containers[0].env[?(@.name==\"${name}\")].valueFrom.secretKeyRef.name}" 2>/dev/null)
  report "runtime-bundle env ${name}: present=$([[ -n "${present}" ]] && echo true || echo false) secretRef=${secret:-none}"
}

env_info SPRING_RABBITMQ_HOST
env_info SPRING_RABBITMQ_USERNAME
env_info SPRING_RABBITMQ_PASSWORD

broker_pod=$(kubectl get pods -n "${NAMESPACE}" -l app.kubernetes.io/name=rabbitmq \
  -o jsonpath='{.items[0].metadata.name}' 2>/dev/null)
report "broker pod: ${broker_pod:-none}"

report "pods (name, ready, restarts):"
kubectl get pods -n "${NAMESPACE}" \
  -o custom-columns=NAME:.metadata.name,READY:.status.containerStatuses[*].ready,RESTARTS:.status.containerStatuses[*].restartCount \
  2>&1 | tee -a "${OUTPUT_FILE}"

if [[ -n "${broker_pod}" ]]; then
  allow_web=$(kubectl exec -n "${NAMESPACE}" "${broker_pod}" -- sh -c 'printf "%s" "${RABBITMQ_MANAGEMENT_ALLOW_WEB_ACCESS:-}"' 2>/dev/null)
  report "broker RABBITMQ_MANAGEMENT_ALLOW_WEB_ACCESS is true: $([[ "${allow_web}" == "true" ]] && echo true || echo false)"

  rb_pw=$(kubectl exec -n "${NAMESPACE}" "deploy/${RB_DEPLOY}" -- sh -c 'printf "%s" "${SPRING_RABBITMQ_PASSWORD:-}"' 2>/dev/null)
  broker_pw=$(kubectl exec -n "${NAMESPACE}" "${broker_pod}" -- sh -c 'printf "%s" "${RABBITMQ_PASSWORD:-}"' 2>/dev/null)
  if [[ -z "${rb_pw}" || -z "${broker_pw}" ]]; then
    report "password comparison: UNSET (rb_set=$([[ -n "${rb_pw}" ]] && echo true || echo false) broker_set=$([[ -n "${broker_pw}" ]] && echo true || echo false))"
  elif [[ "${rb_pw}" == "${broker_pw}" ]]; then
    report "password comparison: MATCH"
  else
    report "password comparison: NO_MATCH"
  fi

  printf '%s' "${rb_pw}" | kubectl exec -i -n "${NAMESPACE}" "${broker_pod}" -- \
    sh -c 'read -r pw; rabbitmqctl authenticate_user activiti "$pw" >/dev/null 2>&1'
  report "broker authenticate_user activiti with runtime-bundle password: exit=$?"
  unset rb_pw broker_pw
fi

count_in_logs() {
  local target="$1" pattern="$2"
  local n
  n=$(kubectl logs -n "${NAMESPACE}" "${target}" --all-containers=true --tail=5000 2>/dev/null | grep -c -E "${pattern}" || true)
  echo "${n}"
}

if [[ -n "${broker_pod}" ]]; then
  report "broker log counts: login_refused=$(count_in_logs "${broker_pod}" 'login.*refused') localhost_only=$(count_in_logs "${broker_pod}" 'can only connect via localhost') invalid_credentials=$(count_in_logs "${broker_pod}" 'invalid credentials')"
fi
report "runtime-bundle log counts: access_refused=$(count_in_logs "deploy/${RB_DEPLOY}" 'ACCESS_REFUSED') started=$(count_in_logs "deploy/${RB_DEPLOY}" 'Started RuntimeBundleApplication') config_failed=$(count_in_logs "deploy/${RB_DEPLOY}" 'Failed to configure|Error creating bean')"

gateway_url="${GATEWAY_PROTOCOL:-http}://${GATEWAY_HOST:-}/rb/actuator/health"
http_code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "${gateway_url}" 2>/dev/null || true)
report "gateway /rb/actuator/health http_code=${http_code:-none}"

exit 0
