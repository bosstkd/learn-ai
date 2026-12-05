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
désactive l'exécution (sortie aléatoire ou dépendant de la machine).

EXÉCUTION DE TOUS LES EXEMPLES (story #105) : chaque AUTRE bloc python (hors invalid/norun) est aussi exécuté, sans
sortie à comparer : il doit se terminer sans exception. Un bloc qui utilise un nom défini plus haut dans le cours
(NameError seul) est rejoué à la suite des blocs python précédents du même fichier (comme dans un notebook) ; s'il
échoue encore par NameError, c'est un extrait qui dépend de code non montré : il doit être annoté `fragment` dans sa
ligne d'ouverture (sinon erreur ; un bloc annoté `fragment` qui s'exécute est refusé : annotation inutile). Module
tiers absent (numpy, torch, sklearn...) = « non exécutable ici », comme ci-dessus.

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


def execute(code):
    """Exécute du code python isolé (python3 -I, dossier temporaire vide, entrée vide) : (code retour, sortie,
    dernière ligne d'erreur), ou None si le délai est dépassé."""
    with tempfile.TemporaryDirectory(prefix="learnai-run-") as folder:
        try:
            result = subprocess.run([sys.executable, "-I", "-c", code], cwd=folder, capture_output=True, text=True,
                                    stdin=subprocess.DEVNULL, timeout=RUN_TIMEOUT,
                                    env={"PATH": "/usr/bin:/bin", "PYTHONHASHSEED": "0"})
        except subprocess.TimeoutExpired:
            return None
    last = result.stderr.strip().split("\n")[-1] if result.stderr.strip() else f"exit code {result.returncode}"
    return result.returncode, result.stdout, (last if result.returncode else "")


def missing_third_party(error):
    """Vrai si l'erreur est un module hors bibliothèque standard absent (numpy, torch...)."""
    missing = MISSING_MODULE.search(error or "")
    return bool(missing) and missing.group(1).split(".")[0] not in sys.stdlib_module_names


def run_error(code, expected):
    """Exécute un exemple python : None si sa sortie est celle attendue, ... s'il n'est pas exécutable ici
    (module hors bibliothèque standard absent), sinon message d'erreur."""
    result = execute(code)
    if result is None:
        return f"still running after {RUN_TIMEOUT} s"
    returncode, stdout, error = result
    if returncode:
        if missing_third_party(error):
            return ...
        return f"fails when run: {error}"
    if normalised(stdout) != normalised(expected):
        return (f"prints {normalised(stdout)!r} but the output block shows {normalised(expected)!r}")
    return None


def smoke_outcome(code, previous, fragment):
    """Story #105 : exécution d'un bloc python sans sortie à comparer. Renvoie (issue, message) avec issue parmi
    "ran" (seul), "continued" (à la suite des blocs précédents), "fragment" (annoté, dépend de code non montré),
    "not-runnable" (module tiers absent), "error"."""
    attempts = [code] + (["\n".join(previous + [code])] if previous else [])
    error = None
    for rank, attempt in enumerate(attempts):
        result = execute(attempt)
        if result is None:
            return "error", f"still running after {RUN_TIMEOUT} s"
        returncode, _, error = result
        if returncode == 0:
            if fragment:
                return "error", "marked `fragment` but runs" + (" after the previous blocks" if rank else "") \
                    + ": remove the annotation"
            return ("continued" if rank else "ran"), None
        if missing_third_party(error):
            return "not-runnable", None
        if not error.startswith("NameError"):
            return "error", f"fails when run{' after the previous blocks' if rank else ''}: {error}"
    if fragment:
        return "fragment", None
    where = ", even after the previous blocks" if previous else ""
    return "error", (f"fails when run{where}: {error} (an extract that relies on code not shown: mark it `fragment` "
                     "in its opening line)")


def smoke_candidates(text):
    """(ligne, code, blocs python précédents, annoté fragment) des blocs python à exécuter sans sortie à comparer :
    ni invalid, ni norun, ni suivis d'un bloc output (déjà exécutés), syntaxe valide."""
    paired = {line for line, _, _ in runnable_pairs(text)}
    previous = []
    for line, lang, info, code, _ in blocks(text):
        if lang != "python" or "invalid" in info or error_of("python", code):
            continue
        if "norun" not in info and line not in paired:
            yield line, code, list(previous), "fragment" in info
        if "fragment" not in info:
            previous.append(code)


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
    smoke = {"ran": 0, "continued": 0, "fragment": 0, "not-runnable": 0, "error": 0}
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
        for line, code, previous, fragment in smoke_candidates(text):
            outcome, message = smoke_outcome(code, previous, fragment)
            smoke[outcome] += 1
            if message:
                problems.append(f"{path.name}:{line} (python) {message}")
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
    print(f"{smoke['ran'] + smoke['continued']} autre(s) exemple(s) python exécuté(s) sans erreur (dont "
          f"{smoke['continued']} à la suite des blocs précédents), {smoke['fragment']} extrait(s) `fragment`, "
          f"{smoke['not-runnable']} non exécutable(s) ici, {smoke['error']} en échec.")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
