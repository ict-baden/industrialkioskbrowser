#!/usr/bin/env bash
# Probiert die Skripte der Workflows mit Wegwerf-Ordnern und Attrappen aus: whatsnew.sh, run-tests.sh, check-manifest.sh,
# no-release.py.
# Läuft in build.yml und lokal (Git Bash):
#
#   .github/scripts/test-scripts.sh
set -euo pipefail
scripts=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

check() { # Beschreibung, erwartet, tatsächlich
  if [ "$2" != "$3" ]; then echo "::error::$1: erwartet „$2“, war „$3“"; exit 1; fi
  echo "ok: $1"
}

# --- whatsnew.sh: Kurztexte für Google Play ---
export GIT_AUTHOR_NAME=Test GIT_AUTHOR_EMAIL=test@example.com GIT_COMMITTER_NAME=Test GIT_COMMITTER_EMAIL=test@example.com
repo="$work/repo"
git init -q -b main "$repo"
cd "$repo"
git config core.autocrlf false
git config commit.gpgsign false
git config tag.gpgsign false
mkdir -p play/whatsnew
de=play/whatsnew/whatsnew-de-DE; en=play/whatsnew/whatsnew-en-US
commit() { git add -A && git commit -q --allow-empty -m "$1"; }

echo "Neu: A" > $de; echo "New: A" > $en; commit "Texte zu 1.0.0"
bash "$scripts/whatsnew.sh" > /dev/null
check "ohne früheres Release bleiben die Texte" "Neu: A / New: A" "$(cat $de) / $(cat $en)"

git tag -a v1.0.0 -m "1.0.0"; commit "Danach nur Code"
bash "$scripts/whatsnew.sh" > /dev/null
check "unverändert seit dem Release: neutrale Texte" "Fehlerbehebungen und Verbesserungen. / Bug fixes and improvements." "$(cat $de) / $(cat $en)"

commit "Release 1.0.1"; git tag -a v1.0.1 -m "1.0.1"
echo "Neu: B" > $de; echo "New: B" > $en; commit "Texte zu 1.1.0"
bash "$scripts/whatsnew.sh" > /dev/null
check "geändert seit dem Release: Texte bleiben" "Neu: B / New: B" "$(cat $de) / $(cat $en)"

git tag -a v1.1.0-rc1 -m "1.1.0-rc1"; commit "Nach der Vorabversion"
bash "$scripts/whatsnew.sh" > /dev/null
check "eine Vorabversion macht die Texte nicht alt" "Neu: B / New: B" "$(cat $de) / $(cat $en)"

git tag -a v1.1.0 -m "1.1.0"
echo "Neu: C" > $de; commit "Nur der deutsche Text zu 1.2.0"
bash "$scripts/whatsnew.sh" > /dev/null
check "jede Sprache für sich" "Neu: C / Bug fixes and improvements." "$(cat $de) / $(cat $en)"
git checkout -q -- .

git clone -q --no-local --depth 1 . "$work/shallow"
cd "$work/shallow"
check "ohne Verlauf (fetch-depth: 1) ein Fehler statt alter Texte" 1 "$(bash "$scripts/whatsnew.sh" > /dev/null 2>&1; echo $?)"

# --- run-tests.sh: genau eine Wiederholung, und nur wenn der Download der Android-Bibliothek scheiterte ---
mkdir -p "$work/gradle"
cd "$work/gradle"
cat > gradlew <<'FAKE'
#!/usr/bin/env bash
# Attrappe: zählt die Läufe; $1 = was im ersten Lauf geschieht, $2 = Ergebnis aller weiteren
n=$(( $(cat runs 2>/dev/null || echo 0) + 1 )); echo "$n" > runs
[ "$n" = 1 ] || exit "$2"
rm -rf app/build/test-results; mkdir -p app/build/test-results/testDebugUnitTest
case "$1" in
  ok) exit 0 ;;
  log) echo "java.lang.AssertionError at MavenArtifactFetcher.java:101"; exit 1 ;;
  xml) sleep 1; echo "	at org.robolectric.internal.dependency.MavenArtifactFetcher.fetchArtifact(MavenArtifactFetcher.java:101)" > app/build/test-results/testDebugUnitTest/TEST-a.xml; exit 1 ;;
  test) echo "FAILED"; echo "java.lang.AssertionError at UrlPolicyTest.kt:20" > app/build/test-results/testDebugUnitTest/TEST-a.xml; exit 3 ;;
esac
FAKE
runs() { # Ergebnis: Exitcode und Zahl der Läufe
  rm -f runs; local code=0
  RETRY_WAIT=0 bash "$scripts/run-tests.sh" bash gradlew "$@" > /dev/null 2>&1 || code=$?
  echo "$code nach $(cat runs)"
}
check "grüner Lauf: keine Wiederholung" "0 nach 1" "$(runs ok 0)"
check "Netzfehler im Protokoll: zweiter Lauf zählt" "0 nach 2" "$(runs log 0)"
check "Netzfehler nur in den Testergebnissen: zweiter Lauf zählt" "0 nach 2" "$(runs xml 0)"
check "Netzfehler bleibt: höchstens zwei Läufe" "1 nach 2" "$(runs log 1)"
check "normaler Testfehler: sofort rot, Exitcode bleibt" "3 nach 1" "$(runs test 0)"

# --- check-manifest.sh: aapt2 als Attrappe, die ein Manifest ausgibt ---
mkdir -p "$work/sdk/build-tools/36.0.0"
printf '#!/usr/bin/env bash\ncat "${@: -1}"\n' > "$work/sdk/build-tools/36.0.0/aapt2"
chmod +x "$work/sdk/build-tools/36.0.0/aapt2"
cd "$work"
manifest() { bash "$scripts/check-manifest.sh" "$1" > /dev/null 2>&1 && echo gut || echo schlecht; }
export ANDROID_HOME="$work/sdk"
optout='A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.webkit.WebView.MetricsOptOut" (Raw: "android.webkit.WebView.MetricsOptOut")
A: http://schemas.android.com/apk/res/android:value(0x01010024)='
backend='A: http://schemas.android.com/apk/res/android:name(0x01010003)="backend:com.google.android.datatransport.cct.CctBackendFactory"'
echo "${optout}true" > good; echo "${optout}false" > off; echo "nichts" > missing
printf '%s\n' "${optout}true" "$backend" > upload
check "Manifest ohne Upload-Backend, WebView abgemeldet" gut "$(manifest good)"
check "Manifest mit Upload-Backend" schlecht "$(manifest upload)"
check "Manifest mit MetricsOptOut=false" schlecht "$(manifest off)"
check "Manifest ohne MetricsOptOut" schlecht "$(manifest missing)"

# --- no-release.py: welcher gemergte Pull Request keine Version veröffentlicht ---
reason() { # Autor, Titel, Labels als JSON
  python3 "$scripts/no-release.py" <<< "{\"user\":{\"login\":\"$1\"},\"title\":\"$2\",\"labels\":$3}"
}
marked="ist als „kein Release“ markiert"
check "ein gewöhnlicher Pull Request veröffentlicht" "" "$(reason mitglied "Fehler behoben" '[{"name":"bug"}]')"
check "Dependabot nie, auch wenn das Label im Repository fehlt" "kommt von Dependabot" "$(reason 'dependabot[bot]' "Bump the gradle group" '[{"name":"dependencies"}]')"
check "Label kein-release" "$marked" "$(reason mitglied "Doku" '[{"name":"bug"},{"name":"kein-release"}]')"
check "Vermerk im Titel" "$marked" "$(reason mitglied "Aufgeräumt [kein Release]" '[]')"
check "gelöschtes Konto" "" "$(python3 "$scripts/no-release.py" <<< '{"user":null,"title":"Alt","labels":[]}')"
check "eine Antwort, die kein Pull Request ist, bricht ab" 1 "$(python3 "$scripts/no-release.py" <<< '{"message":"Not Found"}' > /dev/null 2>&1; echo $?)"
