#!/usr/bin/env bash
set -euo pipefail

MODULE="${1:?usage: create-config-secret.sh <module>}"
NAMESPACE="${NAMESPACE:-health-mr}"
SECRET_NAME="${SECRET_NAME:-${MODULE}-config}"
CONFIG_DIR="${CONFIG_DIR:-java_backend/${MODULE}/src/main/resources}"
SHARED_DIR="${SHARED_DIR:-java_backend/emr-core/src/main/resources}"

declare -A picked=()
args=()

add_dir() {
  local dir="$1" source="$2"
  [[ -d "${dir}" ]] || return 0
  shopt -s nullglob
  for file in "${dir}"/application*.yml "${dir}"/application*.yaml; do
    local name
    name="$(basename "${file}")"
    [[ "${name}" == application-test.yml ]] && continue
    if [[ -n "${picked[${name}]:-}" ]]; then
      echo "중복: ${name} 은(는) ${picked[${name}]} 에도 있어 ${source} 쪽은 건너뜁니다. 내용을 하나로 합쳐 두세요." >&2
      continue
    fi
    picked["${name}"]="${source}"
    args+=("--from-file=${name}=${file}")
  done
  shopt -u nullglob
}

add_dir "${CONFIG_DIR}" "${MODULE}"
add_dir "${SHARED_DIR}" "emr-core"

if [[ ${#args[@]} -eq 0 ]]; then
  echo "설정 파일이 없습니다: ${CONFIG_DIR}" >&2
  exit 1
fi

kubectl get namespace "${NAMESPACE}" >/dev/null 2>&1 || kubectl create namespace "${NAMESPACE}"

kubectl -n "${NAMESPACE}" create secret generic "${SECRET_NAME}" "${args[@]}" \
  --dry-run=client -o yaml | kubectl apply -f -

echo "Secret ${NAMESPACE}/${SECRET_NAME} 적용 완료 (파일 ${#args[@]}개)"
