#!/usr/bin/env bash

# Shared container/Compose helpers. This file is sourced by the lifecycle,
# artifact-install, and interactive-test scripts.

TEST_SERVER_SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TEST_SERVER_ROOT_DIR="$(cd "${TEST_SERVER_SCRIPT_DIR}/.." && pwd)"
TEST_SERVER_DIR="${TEST_SERVER_ROOT_DIR}/test-servers"
TEST_SERVER_COMPOSE_FILE="${TEST_SERVER_DIR}/compose.yaml"
TEST_SERVER_TARGETS=("1.20.1" "1.21.1" "26.1.2")
TEST_SERVER_ENGINE=""

test_server_find_podman_compose() {
  if command -v podman-compose >/dev/null 2>&1 && podman-compose version >/dev/null 2>&1; then
    TEST_SERVER_ENGINE="podman-compose"
    return 0
  fi
  if command -v podman >/dev/null 2>&1 \
    && PODMAN_COMPOSE_PROVIDER="${PODMAN_COMPOSE_PROVIDER:-podman-compose}" podman compose version >/dev/null 2>&1; then
    TEST_SERVER_ENGINE="podman"
    return 0
  fi
  return 1
}

test_server_fail() {
  echo "Error: $*" >&2
  return 1
}

test_server_service() {
  case "$1" in
    1.20.1) echo "mc-1-20-1-forge" ;;
    1.21.1) echo "mc-1-21-1-neoforge" ;;
    26.1.2) echo "mc-26-1-2-neoforge" ;;
    *) test_server_fail "Unsupported target: $1" ;;
  esac
}

test_server_volume() {
  case "$1" in
    1.20.1) echo "bedtimeban-test-mc-1-20-1-forge-data" ;;
    1.21.1) echo "bedtimeban-test-mc-1-21-1-neoforge-data" ;;
    26.1.2) echo "bedtimeban-test-mc-26-1-2-neoforge-data" ;;
    *) test_server_fail "Unsupported target: $1" ;;
  esac
}

test_server_mods_dir() {
  case "$1" in
    1.20.1|1.21.1|26.1.2) echo "${TEST_SERVER_DIR}/mods/$1" ;;
    *) test_server_fail "Unsupported target: $1" ;;
  esac
}

test_server_init_engine() {
  [[ -n "${TEST_SERVER_ENGINE}" ]] && return 0

  case "${BEDTIMEBAN_CONTAINER_ENGINE:-auto}" in
    auto)
      if test_server_find_podman_compose; then
        :
      elif command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1; then
        TEST_SERVER_ENGINE="docker"
      else
        test_server_fail "No working Compose frontend found. In the dev distrobox, install podman-compose with: sudo dnf install podman-compose"
      fi
      ;;
    podman)
      command -v podman >/dev/null 2>&1 || test_server_fail "podman is not installed"
      test_server_find_podman_compose \
        || test_server_fail "podman compose has no working provider. In the dev distrobox, install: sudo dnf install podman-compose"
      ;;
    docker)
      command -v docker >/dev/null 2>&1 || test_server_fail "docker is not installed"
      docker compose version >/dev/null 2>&1 || test_server_fail "docker compose is not available"
      TEST_SERVER_ENGINE="docker"
      ;;
    *)
      test_server_fail "BEDTIMEBAN_CONTAINER_ENGINE must be auto, podman, or docker"
      ;;
  esac
}

test_server_compose() {
  test_server_init_engine || return
  if [[ "${TEST_SERVER_ENGINE}" == "podman-compose" ]]; then
    podman-compose -f "${TEST_SERVER_COMPOSE_FILE}" "$@"
  elif [[ "${TEST_SERVER_ENGINE}" == "podman" ]]; then
    PODMAN_COMPOSE_PROVIDER="${PODMAN_COMPOSE_PROVIDER:-podman-compose}" \
      podman compose -f "${TEST_SERVER_COMPOSE_FILE}" "$@"
  else
    docker compose -f "${TEST_SERVER_COMPOSE_FILE}" "$@"
  fi
}

test_server_compose_target() {
  local target="$1"
  shift
  local service
  service="$(test_server_service "${target}")" || return
  test_server_compose --profile "${service}" "$@"
}

test_server_container() {
  test_server_init_engine || return
  if [[ "${TEST_SERVER_ENGINE}" == podman* ]]; then
    podman "$@"
  else
    docker "$@"
  fi
}

test_server_container_id() {
  local service="$1"
  test_server_init_engine || return
  if [[ "${TEST_SERVER_ENGINE}" == podman* ]]; then
    podman ps --filter "label=io.podman.compose.service=${service}" -q
  else
    docker ps --filter "label=com.docker.compose.service=${service}" -q
  fi
}

test_server_status() {
  local service="$1"
  test_server_init_engine || return
  if [[ "${TEST_SERVER_ENGINE}" == podman* ]]; then
    podman ps -a --filter "label=io.podman.compose.service=${service}" \
      --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
  else
    docker ps -a --filter "label=com.docker.compose.service=${service}" \
      --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
  fi
}

test_server_stage_jar() {
  local target="$1"
  local jar_path="$2"
  local mods_dir
  mods_dir="$(test_server_mods_dir "${target}")" || return
  [[ -f "${jar_path}" ]] || test_server_fail "Jar not found: ${jar_path}"
  mkdir -p "${mods_dir}"
  find "${mods_dir}" -maxdepth 1 -type f -name 'bedtimeban*.jar' -delete
  cp "${jar_path}" "${mods_dir}/"
  echo "Staged ${target}: ${jar_path##*/} -> ${mods_dir}"
}
