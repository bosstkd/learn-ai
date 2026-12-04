#!/usr/bin/env python3
"""Contrôle technique des exemples de code des cours (backend/src/main/resources/courses/*.md).

LanguageTool juge la langue, pas le code : ce script vérifie que chaque bloc délimité est au moins
syntaxiquement valide dans son langage, sans l'exécuter (aucune dépendance installée, aucun effet de bord) :

  python              ast.parse (syntaxe Python 3 de l'interpréteur)
  bash, sh, shell     bash -n (si bash est disponible)
  json                json.loads
  autres langages     non vérifiés (comptés à part)

Un bloc volontairement invalide (contre-exemple montré à l'apprenant) se déclare dans sa ligne d'ouverture avec
l'annotation `invalid` (```python invalid) : il doit alors être REFUSÉ par l'analyseur (sinon échec : l'annotation
ne sert plus).

Usage : python3 scripts/check-code-blocks.py [dossier des cours] ; code de sortie 1 au moindre bloc invalide.
"""
import ast
import json
import re
import shutil
import subprocess
import sys
from pathlib import Path

OPENING = re.compile(r"^ {0,3}(`{3,}|~{3,})\s*([^\s`]*)(.*)$")
SHELLS = {"bash", "sh", "shell", "zsh"}


def blocks(text):
    """(ligne d'ouverture, langage, annotations, code) de chaque bloc délimité (clôture = marqueur sans info)."""
    lines = text.split("\n")
    i = 0
    while i < len(lines):
        match = OPENING.match(lines[i])
        if not match:
            i += 1
            continue
        fence, lang, info = match.group(1), match.group(2).lower(), match.group(3).split()
        end = i + 1
        while end < len(lines):
            stripped = lines[end].strip()
            if stripped.startswith(fence[0] * len(fence)) and stripped.strip(fence[0]) == "":
                break
            end += 1
        yield i + 1, lang, info, "\n".join(lines[i + 1:end])
        i = end + 1


def error_of(lang, code):
    """Message d'erreur de syntaxe, None si valide, ... si le langage n'est pas vérifié."""
    if lang == "python":
        try:
            ast.parse(code)
        except SyntaxError as e:
            return f"line {e.lineno}: {e.msg}"
        return None
    if lang == "json":
        try:
            json.loads(code)
        except ValueError as e:
            return str(e)
        return None
    if lang in SHELLS and shutil.which("bash"):
        result = subprocess.run(["bash", "-n"], input=code, capture_output=True, text=True)
        return (result.stderr.strip() or "bash -n failed") if result.returncode else None
    return ...


def main(argv):
    folder = Path(argv[1]) if len(argv) > 1 else Path(__file__).resolve().parent.parent / "backend/src/main/resources/courses"
    problems, checked, skipped = [], 0, 0
    for path in sorted(folder.glob("*.md")):
        for line, lang, info, code in blocks(path.read_text(encoding="utf-8")):
            error = error_of(lang, code)
            if error is ...:
                skipped += 1
                continue
            checked += 1
            expected_invalid = "invalid" in info
            if error and not expected_invalid:
                problems.append(f"{path.name}:{line} ({lang}) {error}")
            elif not error and expected_invalid:
                problems.append(f"{path.name}:{line} ({lang}) marked `invalid` but parses: remove the annotation")
    for problem in problems:
        print(f"ERREUR {problem}")
    print(f"{checked} bloc(s) de code vérifié(s), {skipped} non vérifiable(s), {len(problems)} erreur(s).")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
