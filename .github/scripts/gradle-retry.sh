#!/usr/bin/env bash
# Runs ./gradlew with the given arguments and retries only when the failure
# looks like a transient network problem (Maven Central 429/5xx, Robolectric's
# MavenArtifactFetcher failing to download its android-all jar, resets and
# timeouts). Genuine compile, test and lint failures fail on the first attempt.
#
# Usage: .github/scripts/gradle-retry.sh <gradle arguments...>
# Env:   GRADLE_RETRY_MAX (default 3) attempts in total.
set -uo pipefail

max="${GRADLE_RETRY_MAX:-3}"
log="$(mktemp)"
trap 'rm -f -- "$log"' EXIT

transient='HTTP/[0-9.]+ (429|5[0-9][0-9])|status code (429|5[0-9][0-9])|response code: (429|5[0-9][0-9])|Too Many Requests|MavenArtifactFetcher|Could not (GET|HEAD|resolve all)|Read timed out|Connection (reset|timed out|refused)|Premature end of Content-Length|SSLHandshakeException|UnknownHostException|Remote host terminated the handshake'

status=1
for attempt in $(seq 1 "$max"); do
  ./gradlew "$@" 2>&1 | tee "$log"
  status="${PIPESTATUS[0]}"
  if [ "$status" -eq 0 ]; then
    exit 0
  fi
  if [ "$attempt" -lt "$max" ] && grep -Eqi "$transient" "$log"; then
    delay=$((attempt * 45))
    echo "::warning::Transient network failure (attempt $attempt of $max); retrying in ${delay}s."
    sleep "$delay"
    continue
  fi
  break
done
exit "$status"
