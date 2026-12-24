"""Sagt, warum der Merge eines Pull Requests keine neue Version veröffentlicht; schreibt nichts, wenn er es tut.

Aufruf aus auto-release.yml, mit dem Pull Request aus der GitHub-API als JSON auf der Standardeingabe:

    python3 .github/scripts/no-release.py <<< "$pr"

Dependabot hängt nicht an einem Label: Ein Label aus dependabot.yml, das es im Repository nicht gibt, lässt GitHub
einfach weg, und das Update einer Bibliothek ginge ungeprüft an alle Geräte aus Google Play.
"""
import json
import sys

sys.stdout.reconfigure(encoding="utf-8", newline="\n")
pr = json.load(sys.stdin.buffer)
labels = [label["name"] for label in pr["labels"]]

if (pr["user"] or {}).get("login") == "dependabot[bot]":
    print("kommt von Dependabot")
elif "kein-release" in labels or "[kein Release]" in pr["title"]:
    print("ist als „kein Release“ markiert")
