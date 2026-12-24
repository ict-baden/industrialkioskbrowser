#!/usr/bin/env bash
# Führt einen Gradle-Lauf mit Tests aus und wiederholt ihn genau einmal, wenn Robolectric seine Android-Bibliothek nicht
# von Maven Central laden konnte (MavenArtifactFetcher im Protokoll oder in den Testergebnissen). Jeder andere Fehler
# bricht sofort ab: Ein Test, der nur manchmal grün ist, soll auffallen.
#
#   .github/scripts/run-tests.sh ./gradlew testDebugUnitTest …
#
# RETRY_WAIT: Sekunden bis zur Wiederholung (60)
set -uo pipefail

log=$(mktemp); started=$(mktemp)
trap 'rm -f "$log" "$started"' EXIT

run() {
  "$@" 2>&1 | tee "$log"
  return "${PIPESTATUS[0]}"
}

# Gradle nennt im Protokoll nur die oberste Zeile eines Fehlers, der ganze Stacktrace steht in den Testergebnissen
download_failed() {
  grep -q MavenArtifactFetcher "$log" && return 0
  [ -d app/build/test-results ] || return 1
  [ -n "$(find app/build/test-results -name '*.xml' -newer "$started" -exec grep -l MavenArtifactFetcher {} +)" ]
}

run "$@"
code=$?
if [ "$code" != 0 ] && download_failed; then
  echo "::warning::Robolectric konnte seine Android-Bibliothek nicht von Maven Central laden. Zweiter und letzter Versuch in ${RETRY_WAIT:-60} s."
  sleep "${RETRY_WAIT:-60}"
  run "$@"
  code=$?
fi
exit "$code"
