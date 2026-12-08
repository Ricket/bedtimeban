#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=test-server-common.sh
source "${SCRIPT_DIR}/test-server-common.sh"

usage() {
  cat <<'EOF'
Usage:
  ./scripts/test-server.sh doctor
  ./scripts/test-server.sh up <1.20.1|1.21.1|26.1.2>
  ./scripts/test-server.sh down <1.20.1|1.21.1|26.1.2>
  ./scripts/test-server.sh status <1.20.1|1.21.1|26.1.2>
  ./scripts/test-server.sh logs <1.20.1|1.21.1|26.1.2>
  ./scripts/test-server.sh clean <1.20.1|1.21.1|26.1.2> [--yes]

All Minecraft services are profile-gated. A bare Compose up starts none of them.
All targets use host port 25565 and are intended to run one at a time.
EOF
}

[[ $# -ge 1 ]] || { usage >&2; exit 2; }
COMMAND="$1"
shift

if [[ "${COMMAND}" == "doctor" ]]; then
  [[ $# -eq 0 ]] || { usage >&2; exit 2; }
  test_server_init_engine
  for target in "${TEST_SERVER_TARGETS[@]}"; do
    test_server_compose_target "${target}" config >/dev/null
  done
  echo "Compose provider: ${TEST_SERVER_ENGINE}"
  echo "Compose configuration is valid; no containers were started."
  exit 0
fi

[[ $# -ge 1 ]] || { usage >&2; exit 2; }
TARGET="$1"
shift
SERVICE="$(test_server_service "${TARGET}")"

case "${COMMAND}" in
  up)
    [[ $# -eq 0 ]] || { usage >&2; exit 2; }
    test_server_compose_target "${TARGET}" up -d "${SERVICE}"
    ;;
  down)
    [[ $# -eq 0 ]] || { usage >&2; exit 2; }
    test_server_compose_target "${TARGET}" stop "${SERVICE}"
    ;;
  status)
    [[ $# -eq 0 ]] || { usage >&2; exit 2; }
    test_server_status "${SERVICE}"
    ;;
  logs)
    [[ $# -eq 0 ]] || { usage >&2; exit 2; }
    test_server_compose_target "${TARGET}" logs -f "${SERVICE}"
    ;;
  clean)
    YES=false
    if [[ "${1:-}" == "--yes" ]]; then YES=true; shift; fi
    [[ $# -eq 0 ]] || { usage >&2; exit 2; }
    if [[ "${YES}" != true ]]; then
      printf 'Permanently delete the disposable %s test-server volume? [y/N] ' "${TARGET}"
      read -r answer
      [[ "${answer}" == "y" || "${answer}" == "Y" || "${answer}" == "yes" ]] || exit 0
    fi
    test_server_compose_target "${TARGET}" stop "${SERVICE}" >/dev/null 2>&1 || true
    test_server_compose_target "${TARGET}" rm -f "${SERVICE}" >/dev/null 2>&1 || true
    volume="$(test_server_volume "${TARGET}")"
    if test_server_container volume inspect "${volume}" >/dev/null 2>&1; then
      test_server_container volume rm "${volume}"
      echo "Deleted disposable volume: ${volume}"
    else
      echo "Disposable volume does not exist: ${volume}"
    fi
    ;;
  *)
    usage >&2
    exit 2
    ;;
esac
