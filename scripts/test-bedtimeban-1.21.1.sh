#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
  exec "${SCRIPT_DIR}/test-bedtimeban-common.sh" --help
fi
[[ $# -eq 0 ]] || {
  echo "Usage: ./scripts/test-bedtimeban-1.21.1.sh" >&2
  exit 2
}

exec "${SCRIPT_DIR}/test-bedtimeban-common.sh" \
  "1.21.1" \
  "neoforge" \
  "${SCRIPT_DIR}/../../server-1.21.1-neoforge" \
  "21"
