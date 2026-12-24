#!/usr/bin/env bash
# Prüft im Manifest einer fertigen APK, dass die Google-Bibliotheken nichts über ihre Nutzung melden können:
# kein Upload-Backend von datatransport (Statistik von ML Kit), keine Diagnosedaten des WebView. Darauf beruhen
# docs/data-and-privacy.md, die Store-Texte und die Antwort „No data collected“ in der Play Console.
#
#   .github/scripts/check-manifest.sh <apk>
set -euo pipefail
apk=${1:?APK angeben}

aapt2=$(ls "$ANDROID_HOME"/build-tools/*/aapt2* | sort -V | tail -n 1)
manifest=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")

failed=0
if grep -F 'backend:' <<< "$manifest"; then
  echo "::error::Im Manifest steht ein Upload-Backend von datatransport: ML Kit könnte Nutzungsstatistik senden"; failed=1
fi
# Der Wert steht in aapt2 in der Zeile nach dem Namen
if ! grep -F -A1 '"android.webkit.WebView.MetricsOptOut"' <<< "$manifest" | grep -qE 'value.*=true'; then
  echo "::error::Im Manifest fehlt android.webkit.WebView.MetricsOptOut=true"; failed=1
fi
[ "$failed" = 0 ] || exit 1
echo "Manifest: kein Versand von Nutzungsstatistik (ML Kit) und Diagnosedaten (WebView)"
