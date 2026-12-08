#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
# shellcheck source=test-server-common.sh
source "${SCRIPT_DIR}/test-server-common.sh"

PLAYER_NAME="${BEDTIMEBAN_TEST_PLAYER:-Ricket}"
TEST_ZONE="${BEDTIMEBAN_TEST_ZONE:-America/Chicago}"
UNKNOWN_UUID="00000000-0000-0000-0000-000000000001"

MC_VERSION=""
LOADER_PROJECT=""
SERVER_SERVICE=""
JAVA_VERSION=""
PLAYER_UUID=""
SERVER_READY=false
AUTO_PASSED=0
CLIENT_PASSED=0
SKIPPED=0
BAN_DURATION_HOURS=8

usage() {
  cat <<'EOF'
Usage: test-bedtimeban-common.sh <mc-version> <loader-project> <java-version>

Internal shared harness used by:
  ./scripts/test-bedtimeban-1.20.1.sh
  ./scripts/test-bedtimeban-1.21.1.sh
  ./scripts/test-bedtimeban-26.1.2.sh

Run both version-specific wrappers separately before release. Stop the first test
server before starting the other because both publish the same local port.

The selected local test server is reset. Existing Bedtime Ban state, player bans,
and operator entries are not preserved.
EOF
}

log() {
  printf '\n==> %s\n' "$*"
}

note() {
  printf '    %s\n' "$*"
}

fail() {
  printf '\nFAIL: %s\n' "$*" >&2
  exit 1
}

require_command() {
  command -v "$1" >/dev/null 2>&1 || fail "Missing required command: $1"
}

confirm() {
  local prompt="$1"
  local answer

  printf '\n%s [y/N] ' "${prompt}"
  read -r answer
  case "${answer}" in
    y|Y|yes|YES|Yes) return 0 ;;
    *) fail "Client-visible check was not confirmed: ${prompt}" ;;
  esac
}

client_check() {
  local command="$1"
  local expected="$2"

  printf '\nIn Minecraft, run:\n\n  %s\n\nExpected:\n\n  %s\n' "${command}" "${expected}"
  confirm "Did you see the expected result?"
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
}

normalize_output() {
  # Strip ANSI controls and normalize Java's localized narrow/non-breaking spaces.
  sed -E $'s/\x1B\\[[0-9;]*[[:alpha:]]//g' \
    | sed $'s/\xE2\x80\xAF/ /g; s/\xC2\xA0/ /g; s/\r//g' \
    | sed -E 's/[[:space:]]+$//'
}

rcon() {
  local command="$1"
  local output status

  set +e
  output="$(test_server_compose_target "${MC_VERSION}" exec -T "${SERVER_SERVICE}" rcon-cli "${command}" 2>&1)"
  status=$?
  set -e
  if (( status != 0 )); then
    printf '%s\n' "${output}" >&2
    fail "RCON command failed (${status}): ${command}"
  fi
  printf '%s\n' "${output}" | normalize_output
}

rcon_expect() {
  local command="$1"
  local expected="$2"
  local output

  output="$(rcon "${command}")"
  if [[ "${output}" != *"${expected}"* ]]; then
    printf 'Command:  %s\nExpected: %s\nActual:   %s\n' "${command}" "${expected}" "${output}" >&2
    fail "Unexpected RCON output"
  fi
  printf 'PASS RCON: %s\n' "${command}"
  AUTO_PASSED=$((AUTO_PASSED + 1))
}

rcon_expect_not() {
  local command="$1"
  local unexpected="$2"
  local output

  output="$(rcon "${command}")"
  if [[ "${output}" == *"${unexpected}"* ]]; then
    printf 'Command:    %s\nUnexpected: %s\nActual:     %s\n' "${command}" "${unexpected}" "${output}" >&2
    fail "Unexpected RCON output"
  fi
  printf 'PASS RCON: %s does not contain %s\n' "${command}" "${unexpected}"
  AUTO_PASSED=$((AUTO_PASSED + 1))
}

best_effort_cleanup() {
  local exit_status=$?
  trap - EXIT INT TERM

  if [[ "${SERVER_READY}" == true ]]; then
    set +e
    test_server_compose_target "${MC_VERSION}" exec -T "${SERVER_SERVICE}" rcon-cli "bedtime cancel ${PLAYER_NAME}" >/dev/null 2>&1
    test_server_compose_target "${MC_VERSION}" exec -T "${SERVER_SERVICE}" rcon-cli "pardon ${PLAYER_NAME}" >/dev/null 2>&1
    test_server_compose_target "${MC_VERSION}" exec -T "${SERVER_SERVICE}" rcon-cli "deop ${PLAYER_NAME}" >/dev/null 2>&1
    set -e
  fi

  if (( exit_status != 0 )); then
    printf '\nThe test stopped early. Best-effort player cleanup was attempted; the server was left running.\n' >&2
  fi
  exit "${exit_status}"
}

compose_container_id() {
  test_server_container_id "${SERVER_SERVICE}" 2>/dev/null || true
}

check_port_owner() {
  local target_id target_short line owner_id owners
  target_id="$(compose_container_id)"
  target_short="${target_id:0:12}"
  owners="$(test_server_container ps --filter publish=25565 --format '{{.ID}} {{.Names}}')"

  [[ -z "${owners}" ]] && return 0
  while IFS= read -r line; do
    [[ -z "${line}" ]] && continue
    owner_id="${line%% *}"
    if [[ -z "${target_short}" || "${owner_id}" != "${target_short}" ]]; then
      fail "Port 25565 is already published by another container: ${line}"
    fi
  done <<<"${owners}"
}

build_and_install() {
  local version_file mod_version jar_path gradlew=./gradlew
  version_file="${ROOT_DIR}/versionProperties/${MC_VERSION}.properties"
  mod_version="$(sed -n 's/^mod_version=//p' "${version_file}")"
  [[ -n "${mod_version}" ]] || fail "Could not read mod_version from ${version_file}"

  log "Building and testing Minecraft ${MC_VERSION} (${LOADER_PROJECT}, Java ${JAVA_VERSION})"
  if [[ "${MC_VERSION}" == "26.1.2" ]]; then
    gradlew=./gradlew26
  fi
  (cd "${ROOT_DIR}" && "${gradlew}" "-PmcVer=${MC_VERSION}" test ":${LOADER_PROJECT}:build")

  jar_path="${ROOT_DIR}/${LOADER_PROJECT}/build/libs/bedtimeban-${mod_version}.jar"
  [[ -f "${jar_path}" ]] || fail "Built mod jar was not found: ${jar_path}"

  log "Stopping the selected server and installing the current build"
  test_server_compose_target "${MC_VERSION}" stop "${SERVER_SERVICE}" >/dev/null 2>&1 || true
  test_server_stage_jar "${MC_VERSION}" "${jar_path}"
}

reset_test_state() {
  log "Resetting disposable test state for ${PLAYER_NAME}"
  test_server_compose_target "${MC_VERSION}" run --rm --no-deps --entrypoint sh "${SERVER_SERVICE}" -c \
    'rm -f /data/serverconfig/bedtimeban-state.json && printf "[]\n" >/data/banned-players.json && printf "[]\n" >/data/ops.json'
}

start_and_wait() {
  local deadline container_id health output status

  log "Starting Minecraft ${MC_VERSION}"
  test_server_compose_target "${MC_VERSION}" up -d "${SERVER_SERVICE}"
  deadline=$((SECONDS + 300))
  while (( SECONDS < deadline )); do
    container_id="$(compose_container_id)"
    if [[ -n "${container_id}" ]]; then
      health="$(test_server_container inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "${container_id}" 2>/dev/null || true)"
      if [[ "${health}" == "healthy" || "${health}" == "running" ]]; then
        set +e
        output="$(test_server_compose_target "${MC_VERSION}" exec -T "${SERVER_SERVICE}" rcon-cli list 2>&1)"
        status=$?
        set -e
        if (( status == 0 )); then
          SERVER_READY=true
          note "Server is ${health}; RCON is ready."
          return 0
        fi
      fi
    fi
    sleep 5
  done

  test_server_compose_target "${MC_VERSION}" logs --tail 80 "${SERVER_SERVICE}" >&2 || true
  fail "Server did not become healthy with working RCON within 5 minutes"
}

wait_for_player_state() {
  local should_be_online="$1"
  local timeout_seconds="${2:-300}"
  local deadline output online=false
  deadline=$((SECONDS + timeout_seconds))

  while (( SECONDS < deadline )); do
    output="$(rcon list)"
    if [[ "${output}" == *"${PLAYER_NAME}"* ]]; then
      online=true
    else
      online=false
    fi
    if [[ "${online}" == "${should_be_online}" ]]; then
      return 0
    fi
    sleep 3
  done
  fail "Timed out waiting for ${PLAYER_NAME} online=${should_be_online}"
}

discover_player_uuid() {
  PLAYER_UUID="$(test_server_compose_target "${MC_VERSION}" exec -T "${SERVER_SERVICE}" cat /data/usercache.json \
    | jq -r --arg name "${PLAYER_NAME}" '.[] | select((.name | ascii_downcase) == ($name | ascii_downcase)) | .uuid' \
    | head -n 1)"
  [[ "${PLAYER_UUID}" =~ ^[0-9a-fA-F-]{36}$ ]] || fail "Could not find ${PLAYER_NAME}'s UUID in the server user cache"
  note "Using ${PLAYER_NAME} UUID ${PLAYER_UUID}"
}

future_epoch() {
  local minutes="$1"
  local now
  now="$(date +%s)"
  printf '%s\n' "$(( (now + (minutes * 60)) / 60 * 60 ))"
}

warning_target_epoch() {
  local warning_minutes="$1"
  local minimum_buffer_seconds="$2"
  local now threshold

  now="$(date +%s)"
  threshold=$(( (now + minimum_buffer_seconds + 59) / 60 * 60 ))
  printf '%s\n' "$((threshold + warning_minutes * 60))"
}

time_input() {
  TZ="${TEST_ZONE}" date -d "@$1" '+%-I:%M%P'
}

display_time() {
  # Java's ZoneId SHORT display for America/Chicago is the generic abbreviation CT.
  TZ="${TEST_ZONE}" date -d "@$1" '+%-I:%M %p CT'
}

relative_word() {
  local target_date today
  target_date="$(TZ="${TEST_ZONE}" date -d "@$1" '+%F')"
  today="$(TZ="${TEST_ZONE}" date '+%F')"
  [[ "${target_date}" == "${today}" ]] && printf 'today\n' || printf 'tomorrow\n'
}

self_set_success() {
  local epoch="$1"
  if [[ "$(relative_word "${epoch}")" == "today" ]]; then
    printf 'Ok, you will be banned at %s for %s hours.\n' "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  else
    printf 'Ok, you will be banned tomorrow at %s for %s hours.\n' "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  fi
}

self_set_same() {
  local epoch="$1"
  if [[ "$(relative_word "${epoch}")" == "today" ]]; then
    printf 'Your bedtime is already set to %s. You will be banned for %s hours.\n' "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  else
    printf 'Your bedtime is already set to tomorrow at %s. You will be banned for %s hours.\n' "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  fi
}

admin_set_success() {
  local epoch="$1"
  if [[ "$(relative_word "${epoch}")" == "today" ]]; then
    printf "Updated %s's bedtime to %s with a ban duration of %s hours.\n" "${PLAYER_NAME}" "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  else
    printf "Updated %s's bedtime to tomorrow at %s with a ban duration of %s hours.\n" "${PLAYER_NAME}" "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  fi
}

admin_set_same() {
  local epoch="$1"
  if [[ "$(relative_word "${epoch}")" == "today" ]]; then
    printf "%s's bedtime is already set to %s with a ban duration of %s hours.\n" "${PLAYER_NAME}" "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  else
    printf "%s's bedtime is already set to tomorrow at %s with a ban duration of %s hours.\n" "${PLAYER_NAME}" "$(display_time "${epoch}")" "${BAN_DURATION_HOURS}"
  fi
}

read_test_state() {
  test_server_compose_target "${MC_VERSION}" exec -T "${SERVER_SERVICE}" cat /data/serverconfig/bedtimeban-state.json
}

assert_duration_override() {
  local expected_hours="$1"
  read_test_state | jq -e --arg uuid "${PLAYER_UUID}" --argjson hours "${expected_hours}" '
    any(.banDurations[]?; .playerUuid == $uuid and .hours == $hours)
  ' >/dev/null || fail "Expected persisted ban duration of ${expected_hours} hours"
  printf 'PASS state: ban duration is %s hours\n' "${expected_hours}"
  AUTO_PASSED=$((AUTO_PASSED + 1))
}

assert_scheduled_end() {
  local target="$1"
  local duration_hours="$2"
  local expected_end
  expected_end="$(date -u -d "@$((target + duration_hours * 60 * 60))" '+%Y-%m-%dT%H:%M:00Z')"
  read_test_state | jq -e --arg uuid "${PLAYER_UUID}" --arg end "${expected_end}" '
    any(.scheduledBans[]?; .playerUuid == $uuid and .end == $end)
  ' >/dev/null || fail "Expected scheduled ban end ${duration_hours} hours after bedtime"
  printf 'PASS state: scheduled ban ends %s hours after bedtime\n' "${duration_hours}"
  AUTO_PASSED=$((AUTO_PASSED + 1))
}

countdown_until() {
  local target_epoch="$1"
  local label="$2"
  local remaining

  while true; do
    remaining=$((target_epoch - $(date +%s)))
    (( remaining <= 0 )) && break
    printf '\rWaiting for %s: %2d:%02d remaining ' "${label}" "$((remaining / 60))" "$((remaining % 60))"
    sleep 1
  done
  printf '\rWaiting for %s: threshold reached.      \n' "${label}"
}

ready_for_timed_test() {
  local label="$1"
  printf '\nGet ready for the %s test. Stay logged in and have chat visible.\n' "${label}"
  printf 'Press Enter when you are ready for the script to calculate the bedtime. '
  read -r
}

schedule_warning_test() {
  local warning_minutes="$1"
  local expected_warning="$2"
  local target warning_epoch

  ready_for_timed_test "${warning_minutes}-minute warning"
  target="$(warning_target_epoch "${warning_minutes}" 20)"
  client_check "/bedtime set $(time_input "${target}")" "$(self_set_success "${target}")"
  warning_epoch=$((target - warning_minutes * 60))
  countdown_until "${warning_epoch}" "${warning_minutes}-minute warning"
  note "The enforcement loop runs once per minute, so the message may take up to about 60 more seconds."
  confirm "Did you see: ${expected_warning}"
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
  rcon_expect "bedtime cancel ${PLAYER_NAME}" "Cancelled the bedtime ban for ${PLAYER_NAME}."
}

configure_safe_world() {
  log "Making the test world safe"
  # Vanilla uses a different success sentence when the world is already peaceful.
  rcon_expect "difficulty peaceful" "difficulty"
  # Minecraft 26.1.2 includes the world clock name in the success sentence.
  rcon_expect "time set 0" " to 0"
}

run_empty_and_admin_tests() {
  local target
  target="$(future_epoch 45)"

  log "Clean-state player commands"
  client_check "/bedtime" "You haven't set a bedtime yet."
  client_check "/bedtime timezone" "You haven't set a timezone yet."
  client_check "/bedtime duration" "Your ban duration is 8 hours."
  client_check "/bedtime duration 4" "Updated your ban duration to 4 hours."
  BAN_DURATION_HOURS=4
  client_check "/bedtime duration" "Your ban duration is 4 hours."
  assert_duration_override 4
  client_check "/bedtime set $(time_input "${target}")" 'You have not configured your timezone yet. Use `/bedtime timezone` to set your timezone first.'
  client_check "/bedtime set invalid" "The time argument should be a valid bedtime like 11:30pm or 23:30."

  log "Server-only command failures"
  rcon_expect "bedtime timezone ${UNKNOWN_UUID} ${TEST_ZONE}" "That player is not known to Bedtime Ban: ${UNKNOWN_UUID}"
  rcon_expect "bedtime set ${UNKNOWN_UUID} $(time_input "${target}")" "That player is not known to Bedtime Ban: ${UNKNOWN_UUID}"
  rcon_expect "bedtime cancel ${UNKNOWN_UUID}" "That player is not known to Bedtime Ban: ${UNKNOWN_UUID}"
  rcon_expect "bedtime duration ${UNKNOWN_UUID} 8" "That player is not known to Bedtime Ban: ${UNKNOWN_UUID}"
  rcon_expect "bedtime duration ${PLAYER_NAME} 3" "Integer must not be less than 4"
  rcon_expect "bedtime duration ${PLAYER_NAME} 13" "Integer must not be more than 12"
  rcon_expect "bedtime duration ${PLAYER_NAME} 4.5" "Invalid integer '4.5'"
  assert_duration_override 4
  rcon_expect "bedtime set ${PLAYER_NAME} invalid" "The time argument should be a valid bedtime like 11:30pm or 23:30."
  rcon_expect "bedtime set ${PLAYER_NAME} $(time_input "${target}")" "${PLAYER_NAME} has not configured a timezone yet."
  rcon_expect "bedtime timezone ${PLAYER_NAME} Invalid/Zone" 'No such timezone. Use a standard timezone ID like "US/Pacific", "America/Chicago", or "EDT".'

  client_check "/bedtime timezone Invalid/Zone" 'No such timezone. Use a standard timezone ID like "US/Pacific", "America/Chicago", or "EDT".'
  client_check "/bedtime timezone ${TEST_ZONE}" "Updated your timezone to Central Time (${TEST_ZONE})."
  client_check "/bedtime timezone" "Your timezone is: Central Time (${TEST_ZONE})"
  rcon_expect "bedtime timezone ${PLAYER_NAME} ${TEST_ZONE}" "Updated ${PLAYER_NAME}'s timezone to Central Time (${TEST_ZONE})."
  rcon_expect "bedtime cancel ${PLAYER_NAME}" "There was not a scheduled bedtime ban for ${PLAYER_NAME}."

  printf '\nIn Minecraft, type `/bedtime ` and press Tab.\n'
  confirm 'As an ordinary player, are the only offered subcommands `duration`, `set`, and `timezone` (with no `cancel`)?'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
}

run_scheduling_tests() {
  local base later earlier admin_later current_hour tomorrow_input tomorrow_epoch

  log "Player scheduling and admin replacement"
  base="$(future_epoch 45)"
  later="$(future_epoch 55)"
  earlier="$(future_epoch 35)"
  admin_later="$(future_epoch 50)"

  client_check "/bedtime set $(time_input "${base}")" "$(self_set_success "${base}")"
  assert_scheduled_end "${base}" 4
  rcon_expect "bedtime duration ${PLAYER_NAME} 12" "Updated ${PLAYER_NAME}'s ban duration to 12 hours."
  BAN_DURATION_HOURS=12
  assert_duration_override 12
  assert_scheduled_end "${base}" 12
  client_check "/bedtime duration" "Your ban duration is 12 hours."
  client_check "/bedtime" "Reminder that your bedtime is: $(display_time "${base}")"
  client_check "/bedtime set $(time_input "${base}")" "$(self_set_same "${base}")"
  client_check "/bedtime set $(time_input "${later}")" "You already have a bedtime set. You can only change it to an earlier future time."
  client_check "/bedtime set $(time_input "${earlier}")" "$(self_set_success "${earlier}")"
  client_check "/bedtime timezone US/Pacific" "You already have a ban scheduled! Cannot change timezone."
  rcon_expect "bedtime set ${PLAYER_NAME} $(time_input "${admin_later}")" "$(admin_set_success "${admin_later}")"
  rcon_expect "bedtime set ${PLAYER_NAME} $(time_input "${admin_later}")" "$(admin_set_same "${admin_later}")"
  rcon_expect "bedtime timezone ${PLAYER_NAME} US/Pacific" "${PLAYER_NAME} already has a scheduled bedtime. Cancel or update it before changing timezone."

  log "Persistence across a server restart"
  note "The server will restart now and disconnect your client."
  test_server_compose_target "${MC_VERSION}" restart "${SERVER_SERVICE}"
  start_and_wait
  configure_safe_world
  printf '\nReconnect as %s. The script will detect you through RCON.\n' "${PLAYER_NAME}"
  wait_for_player_state true 300
  confirm "On login, did you see: Reminder that your bedtime is: $(display_time "${admin_later}")"
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
  assert_duration_override 12
  assert_scheduled_end "${admin_later}" 12
  rcon_expect "bedtime cancel ${PLAYER_NAME}" "Cancelled the bedtime ban for ${PLAYER_NAME}."
  rcon_expect "bedtime cancel ${PLAYER_NAME}" "There was not a scheduled bedtime ban for ${PLAYER_NAME}."

  base="$(future_epoch 40)"
  rcon_expect "bedtime set ${PLAYER_NAME} $(time_input "${base}")" "$(admin_set_success "${base}")"
  rcon_expect "bedtime cancel ${PLAYER_UUID}" "Cancelled the bedtime ban for ${PLAYER_NAME}."

  log "Tomorrow-specific confirmation"
  current_hour="$(TZ="${TEST_ZONE}" date '+%-H')"
  if (( current_hour == 0 )); then
    note "Skipping the tomorrow-specific check because no earlier clock hour exists at midnight."
    SKIPPED=$((SKIPPED + 1))
  else
    tomorrow_input="$(TZ="${TEST_ZONE}" date -d '1 hour ago' '+%-I:00%P')"
    tomorrow_epoch="$(TZ="${TEST_ZONE}" date -d "tomorrow ${tomorrow_input}" '+%s')"
    client_check "/bedtime set ${tomorrow_input}" "$(self_set_success "${tomorrow_epoch}")"
    rcon_expect "bedtime cancel ${PLAYER_NAME}" "Cancelled the bedtime ban for ${PLAYER_NAME}."
  fi
}

run_operator_permission_test() {
  local target
  target="$(future_epoch 40)"

  log "Client command visibility for a level-four operator"
  client_check "/bedtime set $(time_input "${target}")" "$(self_set_success "${target}")"
  rcon_expect "op ${PLAYER_NAME}" "${PLAYER_NAME}"
  note "If tab completion does not refresh immediately, close chat and reopen it."
  printf '\nIn Minecraft, type `/bedtime ` and press Tab while opped.\n'
  confirm 'Are the only offered subcommands still `duration`, `set`, and `timezone` (with no `cancel`)?'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))

  printf '\nNow try `/bedtime cancel` in Minecraft. It must be rejected and must not cancel the schedule.\n'
  confirm 'Was `/bedtime cancel` rejected as unavailable?'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
  printf '\nNow try `/bedtime duration %s 8` in Minecraft. It must be rejected as unavailable.\n' "${PLAYER_NAME}"
  confirm 'Was the targeted duration command rejected while the self-service duration command remained available?'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
  client_check "/bedtime" "Reminder that your bedtime is: $(display_time "${target}")"

  rcon_expect "bedtime cancel ${PLAYER_NAME}" "Cancelled the bedtime ban for ${PLAYER_NAME}."
  rcon_expect "deop ${PLAYER_NAME}" "${PLAYER_NAME}"
}

run_offline_warning_test() {
  local target warning_epoch deadline warnings_consumed=false

  log "Offline warnings are consumed and not replayed"
  ready_for_timed_test "offline warning"
  target="$(warning_target_epoch 5 30)"
  client_check "/bedtime set $(time_input "${target}")" "$(self_set_success "${target}")"
  printf '\nDisconnect from the server now, then confirm below.\n'
  confirm "Have you disconnected ${PLAYER_NAME}?"
  wait_for_player_state false 120

  warning_epoch=$((target - 5 * 60))
  countdown_until "${warning_epoch}" "offline 5-minute threshold"
  note "The threshold has passed. Waiting only until persisted state confirms the server consumed it."
  deadline=$((warning_epoch + 75))
  while (( $(date +%s) < deadline )); do
    if read_test_state 2>/dev/null \
      | jq -e --arg uuid "${PLAYER_UUID}" '
      any(.scheduledBans[]?; .playerUuid == $uuid and .warningsSent >= 2)
    ' >/dev/null 2>&1; then
      warnings_consumed=true
      break
    fi
    printf '\rWaiting for the enforcement pass to consume the warning... '
    sleep 2
  done
  [[ "${warnings_consumed}" == true ]] || fail "The offline 5-minute warning was not consumed within 75 seconds"
  printf '\rWarning consumption confirmed.                              \n'
  AUTO_PASSED=$((AUTO_PASSED + 1))

  printf '\nReconnect now. The script will detect you through RCON.\n'
  wait_for_player_state true 240
  note "Watch chat for 10 seconds. You should see the login reminder, but not a 5-minute warning."
  sleep 10
  confirm "Did you receive the bedtime reminder without a replayed '5 minutes until bedtime!' message?"
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
  rcon_expect "bedtime cancel ${PLAYER_NAME}" "Cancelled the bedtime ban for ${PLAYER_NAME}."
}

assert_final_persisted_state() {
  local target="$1"
  local duration_hours="$2"
  local expected_end deadline
  expected_end="$(date -u -d "@$((target + duration_hours * 60 * 60))" '+%Y-%m-%dT%H:%M:00Z')"

  deadline=$((SECONDS + 15))
  while (( SECONDS < deadline )); do
    if read_test_state 2>/dev/null \
      | jq -e --arg uuid "${PLAYER_UUID}" --arg end "${expected_end}" '
      any(.scheduledBans[]?;
        .playerUuid == $uuid
        and (has("start") | not)
        and .end == $end
        and .reason == "Bedtime"
      )
    ' >/dev/null 2>&1; then
      printf 'PASS state: active ban ends exactly %s hours after bedtime\n' "${duration_hours}"
      AUTO_PASSED=$((AUTO_PASSED + 1))
      return 0
    fi
    sleep 1
  done
  fail "Persisted active-ban state did not contain the expected cleared start and ${duration_hours}-hour end"
}

run_final_ban_test() {
  local target warning_epoch deadline expected_expiration output

  log "One-minute warning, disconnect, and vanilla ban screen"
  ready_for_timed_test "one-minute warning and ban"
  target="$(warning_target_epoch 1 20)"
  client_check "/bedtime set $(time_input "${target}")" "$(self_set_success "${target}")"
  warning_epoch=$((target - 60))
  countdown_until "${warning_epoch}" "1-minute warning"
  note "The enforcement loop may take up to about 60 more seconds."
  confirm 'Did you see: 1 minute until bedtime!'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
  note "Response accepted. Waiting for bedtime to pass and for the server to disconnect ${PLAYER_NAME}."

  deadline=$((target + 120))
  while (( $(date +%s) < deadline )); do
    output="$(rcon list)"
    [[ "${output}" != *"${PLAYER_NAME}"* ]] && break
    sleep 3
  done
  [[ "${output}" != *"${PLAYER_NAME}"* ]] || fail "${PLAYER_NAME} was not disconnected within two minutes after bedtime"
  printf 'PASS RCON: %s is no longer online\n' "${PLAYER_NAME}"
  AUTO_PASSED=$((AUTO_PASSED + 1))
  confirm 'Were you disconnected with: Good night!'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))

  assert_final_persisted_state "${target}" 12
  rcon_expect "banlist players" "${PLAYER_NAME}"
  rcon_expect "bedtime set ${PLAYER_NAME} $(time_input "$(future_epoch 30)")" "Could not set a bedtime for ${PLAYER_NAME} because their bedtime ban is already active."

  rcon_expect "bedtime duration ${PLAYER_NAME} 4" "Updated ${PLAYER_NAME}'s ban duration to 4 hours."
  BAN_DURATION_HOURS=4
  assert_duration_override 4
  assert_final_persisted_state "${target}" 12

  expected_expiration="$(date -u -d "@$((target + 12 * 60 * 60))" '+%Y-%m-%d at %H:%M:%S UTC')"
  printf '\nTry to reconnect. Expected vanilla screen:\n\n'
  printf '  Failed to connect to the server\n\n'
  printf '  You are banned from this server.\n'
  printf '  Reason: Bedtime\n'
  printf '  Your ban will be removed on %s\n' "${expected_expiration}"
  confirm 'Did the connection-failed screen show that reason and exact UTC expiration?'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))

  rcon_expect "bedtime cancel ${PLAYER_NAME}" "Cancelled the bedtime ban for ${PLAYER_NAME}."
  rcon_expect_not "banlist players" "${PLAYER_NAME}"
  printf '\nReconnect one final time.\n'
  wait_for_player_state true 240
  confirm 'Did the final reconnection succeed?'
  CLIENT_PASSED=$((CLIENT_PASSED + 1))
}

main() {
  if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
    usage
    exit 0
  fi
  [[ $# -eq 3 ]] || {
    usage >&2
    exit 2
  }

  MC_VERSION="$1"
  LOADER_PROJECT="$2"
  JAVA_VERSION="$3"
  SERVER_SERVICE="$(test_server_service "${MC_VERSION}")" || exit 1

  require_command jq
  require_command date
  require_command sed
  test_server_init_engine || exit 1
  trap best_effort_cleanup EXIT INT TERM

  log "Bedtime Ban interactive test: Minecraft ${MC_VERSION}"
  note "This will permanently reset Bedtime Ban state, player bans, and operators in the ${MC_VERSION} disposable test volume."
  check_port_owner
  build_and_install
  reset_test_state
  start_and_wait
  configure_safe_world

  printf '\nLaunch Minecraft %s and connect as %s to localhost now.\n' "${MC_VERSION}" "${PLAYER_NAME}"
  wait_for_player_state true 600
  discover_player_uuid

  run_empty_and_admin_tests
  run_scheduling_tests
  run_operator_permission_test
  schedule_warning_test 15 '15 minutes until bedtime!'
  schedule_warning_test 5 '5 minutes until bedtime!'
  run_offline_warning_test
  run_final_ban_test

  log "All Bedtime Ban checks passed for Minecraft ${MC_VERSION}"
  printf 'Automatic checks passed: %d\n' "${AUTO_PASSED}"
  printf 'Client checks confirmed: %d\n' "${CLIENT_PASSED}"
  printf 'Checks skipped:          %d\n' "${SKIPPED}"
  printf 'The server has been left running.\n'
}

main "$@"
