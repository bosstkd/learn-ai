#!/usr/bin/env python3
"""Registre des vérifications MANUELLES du bouton « Copy » avec de vrais lecteurs d'écran (story #111).

Les tests automatiques contrôlent le DOM et l'arbre d'accessibilité de Chromium, pas ce que prononcent NVDA, JAWS ou
VoiceOver : une personne suit la procédure de docs/06-recette-de-livraison.md (« Vérification manuelle avec des
lecteurs d'écran ») et CONSIGNE ici son résultat. Le registre versionné acceptance/screen-reader-checks.json garde
chaque vérification avec l'empreinte SHA-256 du composant vérifié (frontend/src/components/CodeBlock.vue, fins de
ligne normalisées) : une modification du composant, ou une vérification de plus d'un an, la rend PÉRIMÉE.

Commandes :
  status                      état de chaque combinaison exigée (lecteur, système, navigateur) : vérifiée, KO,
                              périmée ou manquante, et la commande « record » à lancer
  record --reader R --reader-version V --platform P --browser B --tester NOM --result ok|ko
         [--failed-step N] [--notes TEXTE] [--date AAAA-MM-JJ] [--app-version COMMIT]
                              consigne une vérification de la version ACTUELLE du composant ; --tester = la personne
                              (jamais une IA) ; ko exige --failed-step (étape 2 à 6 de la procédure)
  check [--strict]            code 1 avec --strict (diffusion publique, LEARNAI_RELEASE=1) si une combinaison n'est
                              pas vérifiée OK pour la version actuelle ; sinon simple avertissement (code 0)

Options communes : --root <dépôt> (défaut : dossier parent de scripts/).
"""
import argparse
import datetime
import hashlib
import json
import re
import sys
from pathlib import Path

REGISTER = "acceptance/screen-reader-checks.json"
COMPONENT = "frontend/src/components/CodeBlock.vue"
VALIDITY_DAYS = 365
STEPS = range(2, 7)
AI_MENTION = re.compile(r"\b(ia|ai|claude|gpt|chatgpt|copilot|llm|assistant|bot|devpilot)\b", re.IGNORECASE)
DEFAULT_REQUIRED = [
    {"reader": "NVDA", "platform": "Windows", "browser": "Firefox"},
    {"reader": "NVDA", "platform": "Windows", "browser": "Chrome"},
    {"reader": "JAWS", "platform": "Windows", "browser": "Chrome"},
    {"reader": "VoiceOver", "platform": "macOS", "browser": "Safari"},
    {"reader": "VoiceOver", "platform": "iOS", "browser": "Safari"},
]


def component_sha256(root):
    text = (Path(root) / COMPONENT).read_text(encoding="utf-8").replace("\r\n", "\n")
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def combo_key(item):
    return (item["reader"].lower(), item["platform"].lower(), item["browser"].lower())


def label(item):
    return f"{item['reader']} / {item['platform']} / {item['browser']}"


class Register:
    def __init__(self, root):
        self.root = Path(root)
        self.file = self.root / REGISTER
        if self.file.exists():
            self.data = json.loads(self.file.read_text(encoding="utf-8"))
        else:
            self.data = {}
        self.data.setdefault("component", COMPONENT)
        self.data.setdefault("required", DEFAULT_REQUIRED)
        self.data.setdefault("checks", [])
        self.sha = component_sha256(self.root)

    def required(self):
        return self.data["required"]

    def state(self, combo, today):
        """(état, dernière vérification) : verified | ko | stale | missing."""
        checks = [c for c in self.data["checks"] if combo_key(c) == combo_key(combo)]
        if not checks:
            return "missing", None
        last = max(checks, key=lambda c: c["date"])
        if last.get("componentSha256") != self.sha:
            return "stale", last
        if (today - datetime.date.fromisoformat(last["date"])).days > VALIDITY_DAYS:
            return "stale", last
        return ("verified" if last.get("result") == "ok" else "ko"), last

    def states(self, today):
        return [(combo, *self.state(combo, today)) for combo in self.required()]

    def record(self, reader, reader_version, platform, browser, tester, result, failed_step, notes, date,
               app_version):
        combo = next((c for c in self.required()
                      if combo_key(c) == (reader.lower(), platform.lower(), browser.lower())), None)
        if combo is None:
            raise SystemExit(f"Unknown combination {reader} / {platform} / {browser}; expected one of: "
                             + "; ".join(label(c) for c in self.required()))
        if not tester.strip() or AI_MENTION.search(tester):
            raise SystemExit("--tester must name the person who listened to the screen reader (no AI mention).")
        if not reader_version.strip():
            raise SystemExit("--reader-version is required.")
        if result not in ("ok", "ko"):
            raise SystemExit("--result must be ok or ko.")
        if result == "ko" and failed_step not in STEPS:
            raise SystemExit("--result ko requires --failed-step (2 to 6, see the procedure).")
        datetime.date.fromisoformat(date)
        entry = {**combo, "readerVersion": reader_version.strip(), "tester": tester.strip(), "date": date,
                 "componentSha256": self.sha, "result": result}
        if app_version:
            entry["appVersion"] = app_version
        if result == "ko":
            entry["failedStep"] = failed_step
        if notes:
            entry["notes"] = notes.strip()
        self.data["checks"].append(entry)
        return entry

    def save(self):
        self.file.parent.mkdir(parents=True, exist_ok=True)
        self.file.write_text(json.dumps(self.data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", default=str(Path(__file__).resolve().parent.parent))
    parser.add_argument("--today", default=None, help=argparse.SUPPRESS)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("status")
    rec = sub.add_parser("record")
    rec.add_argument("--reader", required=True)
    rec.add_argument("--reader-version", required=True)
    rec.add_argument("--platform", required=True)
    rec.add_argument("--browser", required=True)
    rec.add_argument("--tester", required=True)
    rec.add_argument("--result", required=True, choices=("ok", "ko"))
    rec.add_argument("--failed-step", type=int, default=None)
    rec.add_argument("--notes", default="")
    rec.add_argument("--date", default=datetime.date.today().isoformat())
    rec.add_argument("--app-version", default="")
    chk = sub.add_parser("check")
    chk.add_argument("--strict", action="store_true")
    args = parser.parse_args(argv)
    today = datetime.date.fromisoformat(args.today) if args.today else datetime.date.today()
    register = Register(args.root)

    if args.command == "record":
        entry = register.record(args.reader, args.reader_version, args.platform, args.browser, args.tester,
                                args.result, args.failed_step, args.notes, args.date, args.app_version)
        register.save()
        print(f"{label(entry)}: {entry['result'].upper()} recorded ({entry['date']}, {entry['tester']}).")
        return 0

    states = register.states(today)
    verified = sum(1 for _, state, _ in states if state == "verified")
    if args.command == "status":
        for combo, state, last in states:
            detail = f" ({last['date']}, {last['tester']}, {last['reader']} {last['readerVersion']})" if last else ""
            if state == "ko" and last:
                detail += f", failed at step {last.get('failedStep')}"
            print(f"{label(combo):36} {state}{detail}")
    print(f"{verified}/{len(states)} screen reader combination(s) verified for the current Copy button "
          f"({COMPONENT}).")
    pending = [(combo, state) for combo, state, _ in states if state != "verified"]
    if args.command == "status" and pending:
        print("After the manual check (docs/06-recette-de-livraison.md), record each result with:")
        combo = pending[0][0]
        print(f"  python3 scripts/screen-reader-check.py record --reader {combo['reader']} --reader-version <version> "
              f"--platform {combo['platform']} --browser {combo['browser']} --tester \"<your name>\" --result ok|ko "
              "[--failed-step N]")
    if args.command == "check" and pending:
        message = ("screen reader check not done for the current Copy button: "
                   + "; ".join(f"{label(c)} ({s})" for c, s in pending))
        if args.strict:
            print(message, file=sys.stderr)
            return 1
        print(f"Warning: {message}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
