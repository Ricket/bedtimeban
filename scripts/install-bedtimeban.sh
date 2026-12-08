#!/usr/bin/env bash

set -euo pipefail

REPO="Ricket/bedtimeban"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=test-server-common.sh
source "${SCRIPT_DIR}/test-server-common.sh"
TMP_DIR=""
MODE=""
REF=""
TARGETS=()

usage() {
  cat <<'EOF'
Usage:
  ./scripts/install-bedtimeban.sh pr <pr-number> [--target 1.20.1|1.21.1|26.1.2]
  ./scripts/install-bedtimeban.sh run <run-id> [--target 1.20.1|1.21.1|26.1.2]
  ./scripts/install-bedtimeban.sh release <tag> [--target 1.20.1|1.21.1|26.1.2]

Stages Bedtime Ban jars from GitHub for the project-local test servers.
Without --target, stages jars for all supported targets present in the build.
PR mode uses the newest successful CI run for the PR head commit.
Run mode downloads artifacts from the specified GitHub Actions run.
EOF
}

cleanup() {
  if [[ -n "${TMP_DIR}" && -d "${TMP_DIR}" ]]; then
    rm -rf "${TMP_DIR}"
  fi
}

fail() {
  echo "Error: $*" >&2
  exit 1
}

require_command() {
  command -v "$1" >/dev/null 2>&1 || fail "Missing required command: $1"
}

check_gh_auth() {
  gh auth status >/dev/null 2>&1 || fail "GitHub CLI is not authenticated. Run: gh auth login"
}

target_asset_suffix() {
  case "$1" in
    1.20.1) echo "mc1.20.1-forge" ;;
    1.21.1) echo "mc1.21.1-neoforge" ;;
    26.1.2) echo "mc26.1.2-neoforge" ;;
    *) fail "Unsupported target: $1" ;;
  esac
}

ci_artifact_name() {
  local suffix
  suffix="$(target_asset_suffix "$1")" || return
  echo "bedtimeban-ci-${suffix}"
}

release_asset_name() {
  local target="$1"
  local tag="$2"
  local version="${tag#v}"
  local suffix

  suffix="$(target_asset_suffix "${target}")" || return
  echo "bedtimeban-v${version}-${suffix}.jar"
}

install_jar() {
  local target="$1"
  local jar_path="$2"
  test_server_stage_jar "${target}" "${jar_path}"
}

find_downloaded_pr_jar() {
  local target="$1"
  local artifact_dir="${TMP_DIR}/$(ci_artifact_name "${target}")"
  local jar_path

  [[ -d "${artifact_dir}" ]] || fail "Downloaded artifact directory not found: ${artifact_dir}"

  jar_path="$(find "${artifact_dir}" -maxdepth 1 -type f -name 'bedtimeban-*.jar' ! -name '*-sources.jar' | head -n 1)"
  [[ -n "${jar_path}" ]] || fail "No Bedtime Ban jar found in ${artifact_dir}"

  echo "${jar_path}"
}

resolve_pr_run_id() {
  local pr_number="$1"
  local pr_json head_branch head_sha run_id

  pr_json="$(gh pr view "${pr_number}" --repo "${REPO}" --json headRefName,headRefOid)"
  head_branch="$(printf '%s\n' "${pr_json}" | jq -r '.headRefName')"
  head_sha="$(printf '%s\n' "${pr_json}" | jq -r '.headRefOid')"

  [[ -n "${head_branch}" && "${head_branch}" != "null" ]] || fail "Could not resolve branch for PR #${pr_number}"
  [[ -n "${head_sha}" && "${head_sha}" != "null" ]] || fail "Could not resolve head SHA for PR #${pr_number}"

  run_id="$(gh run list \
    --repo "${REPO}" \
    --workflow "CI" \
    --branch "${head_branch}" \
    --event pull_request \
    --json databaseId,headSha,conclusion,status \
    --limit 20 \
    | jq -r --arg head_sha "${head_sha}" '
        map(select(
          .headSha == $head_sha
          and .status == "completed"
          and .conclusion == "success"
        ))
        | first
        | .databaseId // empty
      ')"

  [[ -n "${run_id}" ]] || fail "No successful CI run found for PR #${pr_number} at ${head_sha}"

  echo "${run_id}"
}

pr_artifact_available() {
  local run_id="$1"
  local target="$2"

  gh api "repos/${REPO}/actions/runs/${run_id}/artifacts?per_page=100" \
    | jq -e --arg artifact_name "$(ci_artifact_name "${target}")" '
        any(.artifacts[]?; .name == $artifact_name and .expired == false)
      ' >/dev/null
}

download_pr_artifact() {
  local run_id="$1"
  local target="$2"
  local artifact_name
  local artifact_dir

  artifact_name="$(ci_artifact_name "${target}")"
  artifact_dir="${TMP_DIR}/${artifact_name}"

  if ! pr_artifact_available "${run_id}" "${target}"; then
    echo "Skipping ${target}: CI artifact ${artifact_name} is not available in run ${run_id}"
    return 1
  fi

  mkdir -p "${artifact_dir}"
  gh run download "${run_id}" \
    --repo "${REPO}" \
    --dir "${artifact_dir}" \
    --name "${artifact_name}" >/dev/null
}

download_release_assets() {
  local tag="$1"
  shift
  local patterns=()
  local target asset_name

  mkdir -p "${TMP_DIR}/release"

  for target in "$@"; do
    asset_name="$(release_asset_name "${target}" "${tag}")"
    patterns+=("--pattern" "${asset_name}")
  done

  gh release download "${tag}" --repo "${REPO}" --dir "${TMP_DIR}/release" "${patterns[@]}" >/dev/null
}

parse_args() {
  [[ $# -ge 2 ]] || {
    usage
    exit 1
  }

  MODE="$1"
  REF="$2"
  shift 2

  TARGETS=("${TEST_SERVER_TARGETS[@]}")

  while [[ $# -gt 0 ]]; do
    case "$1" in
      --target)
        [[ $# -ge 2 ]] || fail "Missing value for --target"
        target_asset_suffix "$2" >/dev/null
        TARGETS=("$2")
        shift 2
        ;;
      -h|--help)
        usage
        exit 0
        ;;
      *)
        fail "Unknown argument: $1"
        ;;
    esac
  done

  case "${MODE}" in
    pr)
      [[ "${REF}" =~ ^[0-9]+$ ]] || fail "PR number must be numeric"
      ;;
    run)
      [[ "${REF}" =~ ^[0-9]+$ ]] || fail "Run ID must be numeric"
      ;;
    release)
      [[ -n "${REF}" ]] || fail "Release tag is required"
      ;;
    *)
      fail "Unknown mode: ${MODE}"
      ;;
  esac
}

main() {
  local target jar_path run_id installed_count=0

  require_command gh
  require_command jq
  check_gh_auth

  parse_args "$@"

  TMP_DIR="$(mktemp -d /tmp/bedtimeban-install.XXXXXX)"
  trap cleanup EXIT

  case "${MODE}" in
    pr|run)
      if [[ "${MODE}" == "pr" ]]; then
        run_id="$(resolve_pr_run_id "${REF}")"
      else
        run_id="${REF}"
      fi
      for target in "${TARGETS[@]}"; do
        if ! download_pr_artifact "${run_id}" "${target}"; then
          continue
        fi
        jar_path="$(find_downloaded_pr_jar "${target}")"
        install_jar "${target}" "${jar_path}"
        installed_count=$((installed_count + 1))
      done
      (( installed_count > 0 )) || fail "No requested CI artifacts were ready to install from run ${run_id}"
      ;;
    release)
      download_release_assets "${REF}" "${TARGETS[@]}"
      for target in "${TARGETS[@]}"; do
        jar_path="${TMP_DIR}/release/$(release_asset_name "${target}" "${REF}")"
        if [[ ! -f "${jar_path}" ]]; then
          if (( ${#TARGETS[@]} == 1 )); then
            fail "Downloaded release asset not found: ${jar_path}"
          fi
          echo "Skipping ${target}: release asset ${jar_path##*/} is not available in ${REF}"
          continue
        fi
        install_jar "${target}" "${jar_path}"
        installed_count=$((installed_count + 1))
      done
      (( installed_count > 0 )) || fail "No requested release assets were ready to install from ${REF}"
      ;;
  esac
}

main "$@"
