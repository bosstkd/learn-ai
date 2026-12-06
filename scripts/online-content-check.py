#!/usr/bin/env python3
"""Contrôle rédactionnel (LanguageTool, anglais britannique) des cours GÉRÉS EN LIGNE (story #114).

Les cours créés ou modifiés dans l'administration du contenu ne sont pas dans les fichiers livrés : le contrôle
`mvn -pl content-check -am verify` ne les voit pas. Procédure :

  1. dans l'écran « Content administration », ouvrir le cours et cliquer « Download for the language check »
     (fichier `<courseId>.export.json` = GET /api/admin/courses/<courseId>/export) ;
  2. python3 scripts/online-content-check.py <courseId>.export.json [autres exports...]
     => écrit chaque export au format des fichiers livrés (courses/<id>.md, exams/<id>.json) dans un dossier
     (--out, défaut : dossier temporaire) puis lance content-check (test OnlineContentGrammarTest) dessus ;
  3. corriger les alertes en ligne, recommencer, puis enregistrer la relecture du cours dans l'écran (point
     « english » coché).

Options : --out DIR (dossier écrit, conservé) ; --write-only (n'exécute pas Maven : écrit seulement les fichiers).
Variable MVN : commande Maven (défaut « mvn »). Code de sortie : 0 si aucune alerte, 1 sinon, 2 export invalide.
"""
import argparse
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SLUG = re.compile(r"^[a-z0-9][a-z0-9-]{1,62}$")


def read_export(path):
    """Export d'un cours : {courseId, markdown, exam: {courseId, questions}} ; ValueError si invalide."""
    try:
        data = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as e:
        raise ValueError(f"{path}: unreadable export ({e})")
    course_id = data.get("courseId") if isinstance(data, dict) else None
    if not isinstance(course_id, str) or not SLUG.match(course_id):
        raise ValueError(f"{path}: missing or invalid courseId")
    markdown = data.get("markdown")
    if not isinstance(markdown, str) or not markdown.strip():
        raise ValueError(f"{path}: the course {course_id} has no content")
    exam = data.get("exam") or {}
    questions = exam.get("questions") if isinstance(exam, dict) else None
    return course_id, markdown, questions or []


def write_content(exports, out):
    """Écrit les exports au format des fichiers livrés ; renvoie les identifiants écrits."""
    (out / "courses").mkdir(parents=True, exist_ok=True)
    (out / "exams").mkdir(parents=True, exist_ok=True)
    ids = []
    for course_id, markdown, questions in exports:
        if course_id in ids:
            raise ValueError(f"course {course_id} exported twice")
        ids.append(course_id)
        (out / "courses" / f"{course_id}.md").write_text(markdown.replace("\r\n", "\n"), encoding="utf-8")
        if questions:
            exam = {"courseId": course_id, "questions": questions}
            (out / "exams" / f"{course_id}.json").write_text(json.dumps(exam, indent=2, ensure_ascii=False) + "\n",
                                                             encoding="utf-8")
    return ids


def maven_command(out):
    return os.environ.get("MVN", "mvn").split() + [
        "-q", "-pl", "content-check", "-am", "test", "-Dtest=OnlineContentGrammarTest",
        "-Dsurefire.failIfNoSpecifiedTests=false", f"-Dlearnai.online.dir={out}"]


def main(argv=None):
    parser = argparse.ArgumentParser(description="Language check of courses managed online (LanguageTool).")
    parser.add_argument("exports", nargs="+", help="<courseId>.export.json downloaded from the content administration")
    parser.add_argument("--out", help="folder to write the courses to (kept)")
    parser.add_argument("--write-only", action="store_true", help="write the files, do not run the check")
    args = parser.parse_args(argv)
    try:
        exports = [read_export(p) for p in args.exports]
        out = Path(args.out) if args.out else Path(tempfile.mkdtemp(prefix="learnai-online-"))
        ids = write_content(exports, out.resolve())
    except ValueError as e:
        print(f"ERROR: {e}", file=sys.stderr)
        return 2
    print(f"{len(ids)} course(s) written to {out}: {', '.join(ids)}")
    if args.write_only:
        return 0
    command = maven_command(out.resolve())
    print("Running: " + " ".join(command))
    result = subprocess.run(command, cwd=ROOT)
    if result.returncode != 0:
        print("Language check FAILED: fix the course online (see the ISSUE lines above), export it again and re-run.")
        return 1
    print("Language check OK: you can tick 'english' when recording the review of the course.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
