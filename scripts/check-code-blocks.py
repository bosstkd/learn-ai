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

RÉSULTAT (story #97) : un bloc python suivi DIRECTEMENT (lignes vides seulement entre les deux) d'un bloc
```output est EXÉCUTÉ (python3 -I, dossier temporaire vide, délai RUN_TIMEOUT s) et sa sortie standard doit être
exactement celle du bloc output (espaces de fin de ligne et lignes vides finales ignorés) ; une exception ou une
sortie différente = erreur. Un module absent qui n'est pas de la bibliothèque standard (numpy, torch...) rend le
bloc « non exécutable ici » (compté à part, pas une erreur) ; `norun` dans la ligne d'ouverture du bloc python
désactive l'exécution (sortie aléatoire ou dépendant de la machine). Les autres blocs ne sont pas exécutés.

Usage : python3 scripts/check-code-blocks.py [dossier des cours] ; code de sortie 1 au moindre bloc invalide.
"""
import ast
import json
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

OPENING = re.compile(r"^ {0,3}(`{3,}|~{3,})\s*([^\s`]*)(.*)$")
SHELLS = {"bash", "sh", "shell", "zsh"}
RUN_TIMEOUT = 20
MISSING_MODULE = re.compile(r"ModuleNotFoundError: No module named '([\w.]+)'")


def blocks(text):
    """(ligne d'ouverture, langage, annotations, code, ligne de clôture) de chaque bloc délimité (clôture = marqueur
    sans info) ; lignes numérotées à partir de 1."""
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
        yield i + 1, lang, info, "\n".join(lines[i + 1:end]), end + 1
        i = end + 1


def normalised(output):
    """Sortie comparable : espaces de fin de ligne et lignes vides finales retirés."""
    return "\n".join(line.rstrip() for line in output.rstrip().split("\n"))


def run_error(code, expected):
    """Exécute un exemple python : None si sa sortie est celle attendue, ... s'il n'est pas exécutable ici
    (module hors bibliothèque standard absent), sinon message d'erreur."""
    with tempfile.TemporaryDirectory(prefix="learnai-run-") as folder:
        try:
            result = subprocess.run([sys.executable, "-I", "-c", code], cwd=folder, capture_output=True, text=True,
                                    timeout=RUN_TIMEOUT, env={"PATH": "/usr/bin:/bin", "PYTHONHASHSEED": "0"})
        except subprocess.TimeoutExpired:
            return f"still running after {RUN_TIMEOUT} s"
    if result.returncode:
        missing = MISSING_MODULE.search(result.stderr)
        if missing and missing.group(1).split(".")[0] not in sys.stdlib_module_names:
            return ...
        last = result.stderr.strip().split("\n")[-1] if result.stderr.strip() else f"exit code {result.returncode}"
        return f"fails when run: {last}"
    if normalised(result.stdout) != normalised(expected):
        return (f"prints {normalised(result.stdout)!r} but the output block shows {normalised(expected)!r}")
    return None


def runnable_pairs(text):
    """(ligne, code, sortie attendue) des blocs python directement suivis d'un bloc output (hors invalid/norun)."""
    found = list(blocks(text))
    lines = text.split("\n")
    for current, following in zip(found, found[1:]):
        line, lang, info, code, end = current
        if lang != "python" or following[1] != "output" or "invalid" in info or "norun" in info:
            continue
        if all(not between.strip() for between in lines[end:following[0] - 1]):
            yield line, code, following[3]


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
    problems, checked, skipped, ran, not_runnable = [], 0, 0, 0, 0
    for path in sorted(folder.glob("*.md")):
        text = path.read_text(encoding="utf-8")
        for line, code, expected in runnable_pairs(text):
            if error_of("python", code):
                continue  # erreur de syntaxe déjà signalée ci-dessous
            error = run_error(code, expected)
            if error is ...:
                not_runnable += 1
                continue
            ran += 1
            if error:
                problems.append(f"{path.name}:{line} (python) {error}")
        for line, lang, info, code, _ in blocks(text):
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
    print(f"{ran} exemple(s) exécuté(s) et comparé(s) à leur bloc output, {not_runnable} non exécutable(s) ici.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
