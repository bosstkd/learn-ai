#!/usr/bin/env python3
"""Registre de relecture des TRADUCTIONS françaises (story #139) : backend/src/main/resources/translation-reviews.json.

Le registre des cours (course-review.py, course-reviews.json) ne suit que les fichiers ANGLAIS ; celui-ci suit
chaque UNITÉ de traduction livrée sous backend/src/main/resources/i18n/fr/ :
  course:<id>     i18n/fr/courses/<id>.md, i18n/fr/exams/<id>.json, i18n/fr/recall/<id>.json,
                  i18n/fr/flashcards/<id>.json (ceux qui existent) + leurs sources anglaises
  roadmap:<id>    i18n/fr/roadmap/<id>.json + roadmap/<id>.json
  placement:<id>  i18n/fr/placement/<id>.json + placement/<id>.json
  glossary:definitions
                  glossary/definitions.json (définitions {en, fr} de chaque terme) + i18n/glossary-fr.txt
                  (équivalences français = anglais) : story #142, une case par définition dans la fiche
Empreinte d'une unité (« translationSha256 ») = SHA-256 des lignes « <chemin relatif à resources>:<sha256 du
fichier, fins de ligne normalisées> » triées : modifier la traduction OU sa source anglaise la rend « à relire ».
Calcul identique en Java : com.learnai.i18n.TranslationReviewRegisterTest.

Commandes :
  status                      état de chaque unité (human / ai-assisted / absente, à jour ou non)
  record <unité>... --reviewer NOM --kind human|ai-assisted --notes TEXTE [--date AAAA-MM-JJ] [--sheet FICHE]
                              inscrit la relecture de la version ACTUELLE ; --kind human EXIGE --sheet : la fiche
                              (voir « sheet ») de CETTE version, toutes cases cochées « [x] » : chaque terme technique
                              annoté « français (english) » et chaque liste de réponses acceptées (SHORT_ANSWER) des
                              examens et du rappel confirmés un par un (« humanConfirmations ») ; avec plusieurs
                              unités, --sheet désigne un DOSSIER de fiches ; « all » = toutes les unités
  check [--require-human]     code 1 si une unité livrée n'a pas d'entrée à jour (ou si une entrée ne correspond plus
                              à rien) ; avec --require-human (diffusion publique), aussi si une unité n'a pas été
                              relue par un humain ou si ses éléments n'ont pas tous été confirmés
  sheet [<unité>...] [--out DOSSIER] [--pending] [--force]
                              (story #174 : une fiche de la version actuelle déjà en partie cochée est GARDÉE,
                              --force la réécrit)
                              fiche Markdown par unité pour l'expert (défaut review-sheets/translations/, ignoré par
                              git) : empreinte, les points à vérifier, CHAQUE terme technique annoté, CHAQUE liste
                              de réponses acceptées (français à côté de l'anglais), et la commande « record »
  progress [--sheets DOSSIER] [--json]
                              story #162 : avancement de la relecture humaine d'après les fiches en cours de
                              remplissage (défaut review-sheets/translations/) : pour chaque unité pas encore
                              relue par un humain : « no-sheet », « stale » (fiche d'une ancienne version),
                              « in-progress » (cases cochées / total) ou « ready » (inscriptible) ; code 0
  record --ready --kind human --sheet DOSSIER --reviewer NOM --notes TEXTE
                              story #162 : inscrit d'un coup TOUTES les unités dont la fiche du dossier est
                              entièrement cochée et de la version actuelle (les autres sont listées, inchangées)
  --root DOSSIER              racine du dépôt (tests)
"""
import argparse
import datetime
import hashlib
import json
import re
import sys
from pathlib import Path

CHECKLIST = ["french", "meaning", "technical-terms", "accepted-answers", "code-unchanged"]
CHECKLIST_LABELS = {
    "french": "French is correct and natural (spelling, grammar, typography)",
    "meaning": "The translation says exactly what the English source says, nothing added or lost",
    "technical-terms": "Technical terms: established French term, English term in parentheses at first use",
    "accepted-answers": "Accepted short answers cover the usual French AND English wordings, and only them",
    "code-unchanged": "Code, formulas, identifiers and numbers are unchanged",
}
# Story #142 : le glossaire a sa propre liste (ni réponses acceptées ni code ; l'anglais y est aussi rédigé).
GLOSSARY_CHECKLIST = ["french", "meaning", "technical-terms", "english"]
GLOSSARY_LABELS = {
    "french": "French definitions are correct and natural (spelling, grammar, typography)",
    "meaning": "Each French definition says exactly what its English definition says, and both are accurate",
    "technical-terms": "Each French equivalent (glossary-fr.txt) is the established French term",
    "english": "English definitions are correct British English, short and understandable by a beginner",
}
GLOSSARY_UNIT = "glossary:definitions"
GLOSSARY_FILES = [Path("glossary/definitions.json"), Path("i18n/glossary-fr.txt")]
KINDS = ["human", "ai-assisted"]
RESOURCES = Path("backend/src/main/resources")
REGISTER = RESOURCES / "translation-reviews.json"
COURSE_PARTS = [("courses", ".md"), ("exams", ".json"), ("recall", ".json"), ("flashcards", ".json")]
ITEM = re.compile(r"^- \[( |x|X)\] \{([a-z]+:[^}]+)\}")
TERM = re.compile(r"([\w'’-]+(?:\s+[\w'’-]+){0,3})\s+\(([A-Za-z][A-Za-z0-9' -]{2,}[A-Za-z0-9])\)")
AI_WORDS = re.compile(r"\b(ia|ai|gpt|llm|claude|assist)", re.IGNORECASE)


def file_sha256(path):
    return hashlib.sha256(path.read_bytes().replace(b"\r\n", b"\n")).hexdigest()


def units(root):
    """Unités livrées : {clé: [chemins relatifs à resources (traductions puis sources)]}."""
    res = root / RESOURCES
    fr = res / "i18n" / "fr"
    found = {}
    if (fr / "courses").is_dir():
        for md in sorted((fr / "courses").glob("*.md")):
            cid = md.stem
            files = []
            for folder, ext in COURSE_PARTS:
                rel = Path("i18n/fr") / folder / (cid + ext)
                if (res / rel).exists():
                    files += [rel, Path(folder) / (cid + ext)]
            found["course:" + cid] = files
    for kind in ("roadmap", "placement"):
        if (fr / kind).is_dir():
            for js in sorted((fr / kind).glob("*.json")):
                found[kind + ":" + js.stem] = [Path("i18n/fr") / kind / js.name, Path(kind) / js.name]
    if (res / GLOSSARY_FILES[0]).exists():
        found[GLOSSARY_UNIT] = list(GLOSSARY_FILES)
    return found


def checklist(unit):
    return GLOSSARY_CHECKLIST if unit.startswith("glossary:") else CHECKLIST


def checklist_labels(unit):
    return GLOSSARY_LABELS if unit.startswith("glossary:") else CHECKLIST_LABELS


def term_slug(term):
    """Identifiant d'un terme du glossaire (comme Glossary.slug en Java pour les termes anglais ASCII)."""
    return re.sub(r"(^-|-$)", "", re.sub(r"[^a-z0-9]+", "-", term.strip().lower()))


def glossary_items(root):
    """Une case par définition : {definition:<id>: « terme anglais = terme français — EN: … — FR: … »}."""
    res = root / RESOURCES
    french = {}
    eq = res / GLOSSARY_FILES[1]
    if eq.exists():
        for line in eq.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if not line or line.startswith("#") or line.startswith("!") or line.startswith("=") or "=" not in line:
                continue
            fr, en = (part.strip() for part in line.split("=", 1))
            french[en.split("|")[0].strip().lower()] = fr.split("|")[0].strip()
    found = {}
    data = json.loads((res / GLOSSARY_FILES[0]).read_text(encoding="utf-8"))
    for t in sorted(data.get("terms", []), key=lambda t: t["term"].lower()):
        d = t.get("definition") or {}
        fr_term = french.get(t["term"].lower(), "?")
        found["definition:" + term_slug(t["term"])] = (f"{t['term']} = {fr_term} — EN: {d.get('en', '')} — FR: "
                                                       f"{d.get('fr') or '(missing)'}")
    found.update(sense_items(eq))
    return found


SENSE_DECISION = re.compile(r"^([!=])\s*([a-z0-9]+(?:-[a-z0-9]+)*):\s+(.+?)\s+=\s+(.+)$")


def sense_items(glossary):
    """Story #160 : une case par DÉCISION DE SENS propre à une leçon (« !<id>: … » autre sens, « =<id>: … » même
    sens) : {sense:<id>:<terme anglais>} ; l'expert confirme chaque décision écrite (scripts/term-senses.py)."""
    found = {}
    if not glossary.exists():
        return found
    for line in glossary.read_text(encoding="utf-8").splitlines():
        m = SENSE_DECISION.match(line.strip())
        if not m:
            continue
        mark, course, english = m.group(1), m.group(2), m.group(4).split("|")[0].strip()
        meaning = ("other sense: the lesson does NOT use the shared technical term" if mark == "!"
                   else "same sense: the shared technical term is required in this lesson")
        found[f"sense:{course}:{term_slug(english)}"] = f"{line.strip()} — {meaning}"
    return found


def unit_sha256(root, files):
    res = root / RESOURCES
    lines = []
    for rel in files:
        path = res / rel
        if not path.exists():
            raise SystemExit(f"missing English source {RESOURCES / rel} for its French translation")
        lines.append(f"{rel.as_posix()}:{file_sha256(path)}")
    return hashlib.sha256("\n".join(sorted(lines)).encode("utf-8")).hexdigest()


def body(markdown):
    """Corps d'une leçon (sections, hors titres, code et résumé de leçon), comme i18n/TechnicalTerms (Java)."""
    out, in_sections, fence = [], False, None
    for line in markdown.replace("\r\n", "\n").split("\n"):
        t = line.strip()
        if fence:
            if t.startswith(fence) and t.replace(fence[0], "") == "":
                fence = None
            continue
        if t.startswith("```") or t.startswith("~~~"):
            fence = t[:3]
            continue
        if line.startswith("## "):
            in_sections = True
            continue
        if not in_sections or t.startswith("#"):
            continue
        out.append(re.sub(r"`[^`]*`", " 0 ", t))
    return re.sub(r"\s+", " ", " ".join(out))


def items(root, unit):
    """Éléments à confirmer un par un : {jeton: texte affiché} (ordre du contenu)."""
    res = root / RESOURCES
    kind, ident = unit.split(":", 1)
    if kind == "glossary":
        return glossary_items(root)
    found = {}
    if kind != "course":
        return found
    fr_md = res / "i18n/fr/courses" / (ident + ".md")
    en_md = res / "courses" / (ident + ".md")
    english = body(en_md.read_text(encoding="utf-8")).lower() if en_md.exists() else ""
    for m in TERM.finditer(body(fr_md.read_text(encoding="utf-8")).replace("**", "")):
        en = m.group(2).strip()
        if not re.search(r"(?<![a-z0-9])" + re.escape(en.lower()) + r"(?![a-z0-9])", english):
            continue
        token = "term:" + re.sub(r"\s+", "-", en.lower())
        found.setdefault(token, f"« {m.group(1).strip()} ({en}) »")
    for part in ("exams", "recall"):
        fr_file = res / "i18n/fr" / part / (ident + ".json")
        en_file = res / part / (ident + ".json")
        if not fr_file.exists() or not en_file.exists():
            continue
        en_answers = {q["id"]: q.get("acceptedAnswers") or [] for q in
                      json.loads(en_file.read_text(encoding="utf-8")).get("questions", [])}
        for q in json.loads(fr_file.read_text(encoding="utf-8")).get("questions", []):
            if q.get("acceptedAnswers"):
                token = f"answers:{part[:-1] if part == 'exams' else part}:{q['id']}"
                found[token] = (f"{q.get('prompt', '')} — FR: {' | '.join(q['acceptedAnswers'])} — EN: "
                                f"{' | '.join(en_answers.get(q['id'], []))}")
    return found


def load(root):
    path = root / REGISTER
    if not path.exists():
        return {"translations": {}}
    return json.loads(path.read_text(encoding="utf-8"))


def save(root, register):
    register["translations"] = dict(sorted(register["translations"].items()))
    (root / REGISTER).write_text(json.dumps(register, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def state(root, register, unit, files):
    entry = register["translations"].get(unit)
    if entry is None:
        return "missing", None
    if entry.get("translationSha256") != unit_sha256(root, files):
        return "outdated", entry
    if sorted(entry.get("checked", [])) != sorted(checklist(unit)):
        return "incomplete", entry
    return "up-to-date", entry


def human_complete(root, unit, entry):
    if entry.get("reviewerKind") != "human":
        return False
    confirmed = set(entry.get("humanConfirmations", []))
    return set(items(root, unit)) <= confirmed


def sheet_name(unit):
    return unit.replace(":", "_") + ".md"


def render_sheet(root, unit, files):
    sha = unit_sha256(root, files)
    lines = [f"# Translation review: {unit}", "", f"Translation fingerprint: {sha}", "", "Files:"]
    lines += [f"- {RESOURCES / f}" for f in files]
    lines += ["", "## Checklist", ""]
    labels = checklist_labels(unit)
    lines += [f"- [ ] {{check:{c}}} {labels[c]}" for c in checklist(unit)]
    found = items(root, unit)
    terms = {k: v for k, v in found.items() if k.startswith("term:")}
    answers = {k: v for k, v in found.items() if k.startswith("answers:")}
    definitions = {k: v for k, v in found.items() if k.startswith("definition:")}
    if definitions:
        lines += ["", "## Glossary definitions (English term = French term, both definitions)", ""]
        lines += [f"- [ ] {{{k}}} {v}" for k, v in definitions.items()]
    senses = {k: v for k, v in found.items() if k.startswith("sense:")}
    if senses:
        lines += ["", "## Sense decisions per lesson (shared terms: other sense excluded, same sense required)", ""]
        lines += [f"- [ ] {{{k}}} {v}" for k, v in senses.items()]
    if terms:
        lines += ["", "## Technical terms (French term, English term in parentheses)", ""]
        lines += [f"- [ ] {{{k}}} {v}" for k, v in terms.items()]
    if answers:
        lines += ["", "## Accepted short answers (French and English wordings)", ""]
        lines += [f"- [ ] {{{k}}} {v}" for k, v in answers.items()]
    lines += ["", "Once every box is ticked:", "",
              f"    python3 scripts/translation-review.py record {unit} --kind human --reviewer \"NAME\" "
              f"--notes \"...\" --sheet {sheet_name(unit)}", ""]
    return "\n".join(lines)


def read_sheet(root, unit, files, path):
    text = Path(path).read_text(encoding="utf-8")
    sha = unit_sha256(root, files)
    if f"Translation fingerprint: {sha}" not in text:
        raise SystemExit(f"{path}: the sheet is not the one of the current version of {unit} (run sheet again)")
    ticked, unticked = set(), []
    for line in text.splitlines():
        m = ITEM.match(line.strip())
        if m and m.group(1) in "xX":
            ticked.add(m.group(2))
        elif m:
            unticked.append(m.group(2))
    if unticked:
        raise SystemExit(f"{path}: {len(unticked)} box(es) not ticked, e.g. {unticked[0]}")
    expected = {"check:" + c for c in checklist(unit)} | set(items(root, unit))
    missing = sorted(expected - ticked)
    if missing:
        raise SystemExit(f"{path}: {len(missing)} item(s) removed from the sheet, e.g. {missing[0]}")
    return sorted(t for t in ticked if not t.startswith("check:"))


def sheet_progress(text, sha, expected):
    """Avancement d'une fiche (pur) : (état, cochées, total) ; état stale | in-progress | ready."""
    if f"Translation fingerprint: {sha}" not in text:
        return "stale", 0, len(expected)
    ticked, seen = set(), set()
    for line in text.splitlines():
        m = ITEM.match(line.strip())
        if m:
            seen.add(m.group(2))
            if m.group(1) in "xX":
                ticked.add(m.group(2))
    done = len(ticked & expected)
    complete = expected <= ticked and not (seen - ticked)
    return ("ready" if complete else "in-progress"), done, len(expected)


def unit_progress(root, register, sheets):
    """{unité: (état, cochées, total)} des unités pas encore relues et confirmées par un humain."""
    result = {}
    for unit, files in units(root).items():
        st, entry = state(root, register, unit, files)
        if st == "up-to-date" and human_complete(root, unit, entry):
            continue
        expected = {"check:" + c for c in checklist(unit)} | set(items(root, unit))
        path = Path(sheets) / sheet_name(unit)
        if not path.is_file():
            result[unit] = ("no-sheet", 0, len(expected))
        else:
            result[unit] = sheet_progress(path.read_text(encoding="utf-8"), unit_sha256(root, files), expected)
    return result


def default_sheets(root):
    return root / "review-sheets" / "translations"


def cmd_progress(root, args):
    sheets = Path(args.sheets) if args.sheets else default_sheets(root)
    progress = unit_progress(root, load(root), sheets)
    if args.json:
        print(json.dumps({"sheets": str(sheets), "units": {
            u: {"state": st, "ticked": done, "total": total} for u, (st, done, total) in progress.items()}},
            ensure_ascii=False, indent=2))
        return 0
    for unit, (st, done, total) in progress.items():
        print(f"{unit:40} {st:12} {done}/{total} box(es) ticked")
    ready = [u for u, (st, _, _) in progress.items() if st == "ready"]
    print(f"{len(progress)} unit(s) awaiting a human review, {len(ready)} ready to record"
          + (f" : python3 scripts/translation-review.py record --ready --kind human --sheet {sheets} "
             "--reviewer \"NAME\" --notes \"...\"" if ready else ""))
    return 0


def cmd_status(root, args):
    register = load(root)
    for unit, files in units(root).items():
        st, entry = state(root, register, unit, files)
        kind = entry.get("reviewerKind", "-") if entry else "-"
        pending = len(set(items(root, unit)) - set(entry.get("humanConfirmations", []))) if entry else len(items(root, unit))
        print(f"{unit:40} {st:11} {kind:12} {pending} element(s) awaiting a human confirmation")
    return 0


def cmd_check(root, args):
    register = load(root)
    shipped = units(root)
    errors = []
    for unit, files in shipped.items():
        st, entry = state(root, register, unit, files)
        if st != "up-to-date":
            errors.append(f"{unit}: review {st} (python3 scripts/translation-review.py record {unit} ...)")
        elif args.require_human and not human_complete(root, unit, entry):
            errors.append(f"{unit}: not reviewed and confirmed by a human expert (sheet, then record --kind human)")
    for unit in register["translations"]:
        if unit not in shipped:
            errors.append(f"{unit}: entry without any shipped translation")
    for e in errors:
        print("ERROR " + e, file=sys.stderr)
    if not errors:
        print(f"translation reviews: {len(shipped)} unit(s) up to date"
              + (" and confirmed by a human" if args.require_human else ""))
    return 1 if errors else 0


def selected(root, names):
    shipped = units(root)
    if not names or names == ["all"]:
        return shipped
    unknown = [n for n in names if n not in shipped]
    if unknown:
        raise SystemExit(f"unknown translation unit(s): {', '.join(unknown)} (known: course:<id>, roadmap:<id>, "
                         f"placement:<id>, {GLOSSARY_UNIT})")
    return {n: shipped[n] for n in names}


def cmd_record(root, args):
    if args.kind == "human":
        if not args.sheet:
            raise SystemExit("--kind human requires --sheet (the ticked review sheet of the current version)")
        if AI_WORDS.search(args.reviewer):
            raise SystemExit("--kind human: the reviewer must be a human expert (no mention of AI)")
    register = load(root)
    if args.ready:
        if args.units or args.kind != "human" or not args.sheet or not Path(args.sheet).is_dir():
            raise SystemExit("--ready: no unit name, --kind human and --sheet DIRECTORY of filled sheets")
        progress = unit_progress(root, register, args.sheet)
        ready = [u for u, (st, _, _) in progress.items() if st == "ready"]
        for unit, (st, done, total) in progress.items():
            if st != "ready":
                print(f"{unit}: not recorded ({st}, {done}/{total} box(es) ticked)")
        if not ready:
            raise SystemExit("--ready: no fully ticked sheet of the current version in " + args.sheet)
        chosen = selected(root, ready)
    else:
        if not args.units:
            raise SystemExit("record: name the unit(s) (or \"all\"), or use --ready")
        chosen = selected(root, args.units)
    date = args.date or datetime.date.today().isoformat()
    for unit, files in chosen.items():
        entry = {
            "translationSha256": unit_sha256(root, files),
            "files": [f.as_posix() for f in files],
            "reviewedAt": date,
            "reviewer": args.reviewer,
            "reviewerKind": args.kind,
            "checked": list(checklist(unit)),
            "notes": args.notes,
        }
        if args.kind == "human":
            sheet = Path(args.sheet)
            if len(chosen) > 1 or sheet.is_dir() or args.ready:
                sheet = sheet / sheet_name(unit)
            entry["humanConfirmations"] = read_sheet(root, unit, files, sheet)
        register["translations"][unit] = entry
        print(f"{unit}: {args.kind} review recorded")
    save(root, register)
    return 0


def keeps_sheet(text, sha):
    """Story #174 (pur) : une fiche de la version ACTUELLE déjà en partie cochée n'est jamais réécrite par `sheet`
    (le travail de l'expert serait perdu) ; une fiche périmée ou vierge peut l'être."""
    if f"Translation fingerprint: {sha}" not in text:
        return False
    return any((m := ITEM.match(line.strip())) and m.group(1) in "xX" for line in text.splitlines())


def cmd_sheet(root, args):
    out = Path(args.out) if args.out else default_sheets(root)
    out.mkdir(parents=True, exist_ok=True)
    register = load(root)
    count, kept = 0, []
    for unit, files in selected(root, args.units).items():
        st, entry = state(root, register, unit, files)
        if args.pending and st == "up-to-date" and human_complete(root, unit, entry):
            continue
        path = out / sheet_name(unit)
        if not args.force and path.is_file() and keeps_sheet(path.read_text(encoding="utf-8"),
                                                             unit_sha256(root, files)):
            kept.append(unit)
            continue
        path.write_text(render_sheet(root, unit, files), encoding="utf-8")
        count += 1
    print(f"{count} sheet(s) written to {out}"
          + (f"; {len(kept)} sheet(s) already being ticked kept (--force to rewrite): {', '.join(kept)}"
             if kept else ""))
    return 0


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", default=str(Path(__file__).resolve().parent.parent))
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("status")
    chk = sub.add_parser("check")
    chk.add_argument("--require-human", action="store_true")
    rec = sub.add_parser("record")
    rec.add_argument("units", nargs="*")
    rec.add_argument("--ready", action="store_true")
    rec.add_argument("--reviewer", required=True)
    rec.add_argument("--kind", choices=KINDS, required=True)
    rec.add_argument("--notes", required=True)
    rec.add_argument("--date")
    rec.add_argument("--sheet")
    sht = sub.add_parser("sheet")
    sht.add_argument("units", nargs="*")
    sht.add_argument("--out")
    sht.add_argument("--pending", action="store_true")
    sht.add_argument("--force", action="store_true")
    prg = sub.add_parser("progress")
    prg.add_argument("--sheets")
    prg.add_argument("--json", action="store_true")
    args = parser.parse_args(argv)
    root = Path(args.root)
    return {"progress": cmd_progress, "status": cmd_status, "check": cmd_check, "record": cmd_record, "sheet": cmd_sheet}[args.command](root, args)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
