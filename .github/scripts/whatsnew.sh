#!/usr/bin/env bash
# Kurztexte für Google Play (play/whatsnew/whatsnew-<Sprache>) vor einem Release: Eine Datei, die seit dem letzten
# Release niemand angefasst hat, beschreibt noch die vorige Version. Sie bekommt einen neutralen Text, damit Play nicht
# alte Neuigkeiten zu einer neuen Version zeigt. Geänderte Dateien bleiben, wie sie sind.
#
# Aufruf aus auto-release.yml vor dem Release-Commit; braucht den ganzen Verlauf mit Tags (fetch-depth: 0).
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

if [ "$(git rev-parse --is-shallow-repository)" = true ]; then
  echo "::error::whatsnew.sh braucht den ganzen Verlauf mit Tags (actions/checkout mit fetch-depth: 0)"; exit 1
fi

# Vorabversionen (v1.2.3-rc1) zählen nicht: Sie gehen nur an den internen Test, ihre Texte sind für alle anderen noch neu
last=$(git describe --tags --match 'v[0-9]*' --exclude '*-*' --abbrev=0 2>/dev/null || true)
if [ -z "$last" ]; then echo "Kein früheres Release gefunden, die Kurztexte bleiben."; exit 0; fi

for file in play/whatsnew/whatsnew-*; do
  if [ -n "$(git diff --name-only "$last" -- "$file")" ]; then
    echo "$file: seit $last geändert, bleibt."
    continue
  fi
  case "$file" in
    *-de-*) echo "Fehlerbehebungen und Verbesserungen." > "$file" ;;
    *) echo "Bug fixes and improvements." > "$file" ;;
  esac
  echo "::notice::$file: seit $last nicht geändert, neutraler Text eingetragen."
done
