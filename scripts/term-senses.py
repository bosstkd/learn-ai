#!/usr/bin/env python3
"""Décisions de SENS des termes partagés (story #160) : backend/src/main/resources/i18n/glossary-fr.txt.

Un terme annoté en gras dans au moins deux leçons françaises est imposé à toute leçon dont la leçon anglaise
l'emploie (com.learnai.i18n.TechnicalTerms). L'heuristique de contexte ne décide jamais seule : quand une leçon
attend une décision (autre sens présumé sans ligne écrite, ou même sens présumé alors que la 1re occurrence
française n'est pas annotée), le test TechnicalTermsTest échoue et écrit le rapport
backend/target/shared-term-decisions.json (format learnai-shared-term-decisions/1). Ce script lit ce rapport et
ÉCRIT la décision du rédacteur dans le glossaire : plus aucune ligne à recopier à la main.

Commandes :
  list                              décisions en attente (leçon, terme, présomption, lignes possibles)
  decide <cours> <anglais> other|same --reason TEXTE
                                    other = la leçon emploie le terme dans un AUTRE sens : ajoute « !<cours>: … » ;
                                    same  = même sens alors que l'heuristique présumait un autre sens : ajoute
                                    « =<cours>: … » (terme imposé ; annoter ensuite la leçon française). Pour un
                                    même sens PRÉSUMÉ, « same » est refusé : il suffit d'annoter la leçon.
                                    La raison est écrite en commentaire au-dessus de la ligne.
  --report FICHIER / --root DOSSIER (tests)

Le rapport doit être celui des fichiers ACTUELS (empreinte inputsSha256 = glossaire + leçons FR et EN, calcul
identique à TechnicalTermsTest.inputsSha256) : sinon relancer
  mvn -pl backend -am test -Dtest=TechnicalTermsTest -Dsurefire.failIfNoSpecifiedTests=false
Après une décision : relancer ce test puis « translation-review.py record glossary:definitions … » (le glossaire
fait partie de l'unité de traduction glossary:definitions).
"""
import argparse
import hashlib
import json
import sys
from pathlib import Path

FORMAT = "learnai-shared-term-decisions/1"
RESOURCES = Path("backend/src/main/resources")
GLOSSARY = RESOURCES / "i18n/glossary-fr.txt"
FRENCH_COURSES = RESOURCES / "i18n/fr/courses"
ENGLISH_COURSES = RESOURCES / "courses"
REPORT = Path("backend/target/shared-term-decisions.json")
MIN_REASON = 10


class Refused(Exception):
    pass


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def inputs_sha256(root):
    resources = root / RESOURCES
    files = [root / GLOSSARY]
    for folder in (root / FRENCH_COURSES, root / ENGLISH_COURSES):
        files += sorted(p for p in folder.iterdir() if p.suffix == ".md")
    lines = sorted(f"{p.relative_to(resources).as_posix()}:{sha256(p.read_bytes())}" for p in files)
    return sha256(("\n".join(lines) + "\n").encode("utf-8"))


def load_report(root, report_path):
    path = report_path or root / REPORT
    if not path.is_file():
        raise Refused(f"no report {path}: run TechnicalTermsTest first "
                      "(mvn -pl backend -am test -Dtest=TechnicalTermsTest -Dsurefire.failIfNoSpecifiedTests=false)")
    report = json.loads(path.read_text(encoding="utf-8"))
    if report.get("format") != FORMAT:
        raise Refused(f"{path}: unknown format {report.get('format')!r}")
    if report.get("inputsSha256") != inputs_sha256(root):
        raise Refused(f"{path} is out of date (glossary or lessons changed since): run TechnicalTermsTest again")
    return report["decisions"]


def describe(d):
    lines = [f"{d['courseId']} | {d['english']} | presumed {d['presumption'].lower().replace('_', ' ')} "
             f"(similarity {d['similarity']}, annotated in {', '.join(d['annotatedIn'])})",
             f"    other sense: {d['otherSenseLine']}"]
    if d.get("sameSenseLine"):
        lines.append(f"    same sense:  {d['sameSenseLine']}")
    else:
        lines.append(f"    same sense:  annotate the first French occurrence with ({d['english']})")
    return "\n".join(lines)


def insert_line(text, comment, line):
    """Insère après la dernière décision propre à une leçon (« !<id>: » / « =<id>: »), sinon après l'en-tête."""
    rows = text.split("\n")
    last = -1
    header_end = 0
    for i, row in enumerate(rows):
        stripped = row.strip()
        if stripped.startswith("#") and header_end == i:
            header_end = i + 1
        if (stripped.startswith("!") or stripped.startswith("=")) and ":" in stripped.split(" = ")[0]:
            last = i
    at = last + 1 if last >= 0 else header_end
    rows[at:at] = [comment, line]
    return "\n".join(rows)


def decide(root, report_path, course, english, choice, reason):
    if reason is None or len(reason.strip()) < MIN_REASON:
        raise Refused(f"--reason is required (at least {MIN_REASON} characters): why this sense?")
    if "\n" in reason:
        raise Refused("--reason must fit on one line")
    decisions = load_report(root, report_path)
    match = [d for d in decisions if d["courseId"] == course and d["english"].lower() == english.lower()]
    if not match:
        pending = ", ".join(f"{d['courseId']}/{d['english']}" for d in decisions) or "none"
        raise Refused(f"no pending decision for {course} / {english} (pending: {pending})")
    d = match[0]
    if choice == "other":
        line = d["otherSenseLine"]
    elif d.get("sameSenseLine"):
        line = d["sameSenseLine"]
    else:
        raise Refused(f"same sense is already presumed for {course} / {d['english']}: no line to write, annotate the "
                      f"first French occurrence in i18n/fr/courses/{course}.md with ({d['english']})")
    glossary = root / GLOSSARY
    text = glossary.read_text(encoding="utf-8")
    if any(row.strip() == line for row in text.split("\n")):
        raise Refused(f"{line!r} is already in the glossary")
    comment = f"# Story #160 décision : {course} / {d['english']} = {'autre sens' if choice == 'other' else 'même sens'}" \
              f" ; {reason.strip()}"
    glossary.write_text(insert_line(text, comment, line), encoding="utf-8")
    return line


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument("--report", type=Path)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("list")
    dec = sub.add_parser("decide")
    dec.add_argument("course")
    dec.add_argument("english")
    dec.add_argument("choice", choices=["other", "same"])
    dec.add_argument("--reason")
    args = parser.parse_args(argv)
    try:
        if args.command == "list":
            decisions = load_report(args.root, args.report)
            if not decisions:
                print("No shared term waits for a sense decision.")
            for d in decisions:
                print(describe(d))
            return 0
        line = decide(args.root, args.report, args.course, args.english, args.choice, args.reason)
        print(f"Added to {GLOSSARY}: {line}")
        print("Next: run TechnicalTermsTest again, then "
              "scripts/translation-review.py record glossary:definitions --kind … --reviewer … --notes …")
        return 0
    except Refused as e:
        print(f"Refused: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
