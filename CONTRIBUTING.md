# Mitmachen / Contributing

Danke für Ihr Interesse! Thank you for your interest!

## Vor größeren Änderungen / Before larger changes

Bitte erst ein Issue anlegen und den Plan kurz beschreiben. So vermeiden wir doppelte Arbeit.
Please open an issue first and describe your plan.

## Pull Requests

- Ein Thema pro Pull Request, mit Tests.
- `./gradlew testDebugUnitTest lintDebug` muss grün sein.
- Keine neuen Abhängigkeiten ohne Rücksprache. Nur freizügige Lizenzen (MIT, BSD, Apache-2.0, ISC), keine GPL/AGPL.
- Keine Passwörter, internen Hostnamen oder Kundendaten in Code, Tests oder Screenshots.

### Für Maintainer / For maintainers

Der Merge eines Pull Requests veröffentlicht sofort eine neue Version, auch bei Google Play (`.github/workflows/auto-release.yml`).
Soll er das nicht, **vor** dem Merge `[kein Release]` in den Titel schreiben oder das Label `kein-release` setzen.

Merging a pull request publishes a new version right away, on Google Play too. To avoid that, put `[kein Release]` into
the title or set the label `kein-release` **before** merging. See [Automatic release](docs/play-store.md#automatic-release).

## Developer Certificate of Origin (DCO)

Mit jedem Commit bestätigen Sie, dass Sie den Beitrag unter der Lizenz dieses Projekts (MIT) einbringen dürfen ([developercertificate.org](https://developercertificate.org/)). Dafür jeden Commit mit `-s` erstellen:

By contributing you certify the [DCO](https://developercertificate.org/). Sign off every commit:

```
git commit -s -m "Fehler beim Lesen leerer Dateien behoben"
```

Das fügt `Signed-off-by: Name <E-Mail>` hinzu.
