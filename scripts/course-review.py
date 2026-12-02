#!/usr/bin/env python3
"""Registre de relecture des cours (backend/src/test/resources/course-reviews.json).

Commandes :
  status                      état de chaque cours : type de relecture (human / ai-assisted), à jour ou non
  record <courseId>... --reviewer NOM --kind human|ai-assisted --notes TEXTE [--date AAAA-MM-JJ] [--append-notes]
                              inscrit la relecture de la version ACTUELLE du cours et de son examen
                              (empreintes SHA-256, date, relecteur, six points vérifiés, questions de l'examen)
  check [--require-human]     code 1 si une entrée manque ou n'est plus à jour ; avec --require-human (diffusion
                              publique), aussi si un cours n'a pas été relu par un humain

Options communes : --root <dépôt> (défaut : dossier parent de scripts/).
Même calcul d'empreinte que CourseReviewRegisterTest (UTF-8, fins de ligne normalisées en LF).
Procédure : docs/05-redaction-des-cours.md.
"""
import argparse
import datetime
import hashlib
import json
import re
import sys
from pathlib import Path

CHECKLIST = ["english", "technical-accuracy", "fit-with-summary", "anchoring", "exam", "originality"]
KINDS = ("human", "ai-assisted")
# Un relecteur humain est nommé : pas de mention d'une IA (« IA », « AI », « assistée »...).
AI_MENTION = re.compile(r"\b(IA|AI|assist[ée]e?|assisted|LLM|GPT|Claude)\b", re.IGNORECASE)


def sha256(path):
    text = path.read_text(encoding="utf-8").replace("\r\n", "\n")
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


class Register:
    def __init__(self, root):
        self.root = Path(root)
        self.courses = self.root / "backend/src/main/resources/courses"
        self.exams = self.root / "backend/src/main/resources/exams"
        self.file = self.root / "backend/src/test/resources/course-reviews.json"
        self.data = json.loads(self.file.read_text(encoding="utf-8"))

    def course_ids(self):
        return sorted(p.stem for p in self.courses.glob("*.md"))

    def current(self, course_id):
        exam = self.exams / f"{course_id}.json"
        questions = [q["id"] for q in json.loads(exam.read_text(encoding="utf-8"))["questions"]]
        return sha256(self.courses / f"{course_id}.md"), sha256(exam), questions

    def state(self, course_id):
        entry = self.data["courses"].get(course_id)
        if entry is None:
            return "missing", None
        course, exam, questions = self.current(course_id)
        up_to_date = (entry.get("courseSha256") == course and entry.get("examSha256") == exam
                      and sorted(entry.get("examQuestionsReviewed", [])) == sorted(questions))
        return ("up-to-date" if up_to_date else "stale"), entry.get("reviewerKind", "?")

    def record(self, course_id, reviewer, kind, notes, date, append=False):
        if course_id not in self.course_ids():
            raise SystemExit(f"Unknown course: {course_id}")
        if not reviewer.strip() or not notes.strip():
            raise SystemExit("--reviewer and --notes are required.")
        if kind not in KINDS:
            raise SystemExit(f"--kind must be one of {KINDS}")
        if kind == "human" and AI_MENTION.search(reviewer):
            raise SystemExit("A human review names the human reviewer (no AI mention in --reviewer).")
        course, exam, questions = self.current(course_id)
        previous = self.data["courses"].get(course_id, {}).get("notes", "")
        if append and previous:
            notes = previous.rstrip() + " " + notes.strip()
        self.data["courses"][course_id] = {
            "courseSha256": course,
            "examSha256": exam,
            "reviewedAt": date,
            "reviewer": reviewer.strip(),
            "reviewerKind": kind,
            "checked": list(CHECKLIST),
            "notes": notes.strip(),
            "examQuestionsReviewed": questions,
        }

    def save(self):
        ordered = {"courses": dict(sorted(self.data["courses"].items()))}
        self.file.write_text(json.dumps(ordered, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--root", default=str(Path(__file__).resolve().parent.parent))
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("status")
    rec = sub.add_parser("record")
    rec.add_argument("course_ids", nargs="+")
    rec.add_argument("--reviewer", required=True)
    rec.add_argument("--kind", required=True, choices=KINDS)
    rec.add_argument("--notes", required=True)
    rec.add_argument("--date", default=datetime.date.today().isoformat())
    rec.add_argument("--append-notes", action="store_true", help="ajoute --notes aux notes existantes")
    chk = sub.add_parser("check")
    chk.add_argument("--require-human", action="store_true")
    args = parser.parse_args(argv)

    register = Register(args.root)
    if args.command == "record":
        for course_id in args.course_ids:
            register.record(course_id, args.reviewer, args.kind, args.notes, args.date, args.append_notes)
            print(f"{course_id}: {args.kind} review recorded ({args.date}, {args.reviewer.strip()}).")
        register.save()
        return 0

    problems = []
    human = 0
    for course_id in register.course_ids():
        state, kind = register.state(course_id)
        human += kind == "human" and state == "up-to-date"
        if args.command == "status":
            print(f"{course_id:32} {state:11} {kind}")
        if state != "up-to-date":
            problems.append(f"{course_id}: review {state}")
        elif args.command == "check" and args.require_human and kind != "human":
            problems.append(f"{course_id}: awaiting a human review (current: {kind})")
    total = len(register.course_ids())
    print(f"{human}/{total} course(s) reviewed by a human in their current version.")
    if args.command == "check":
        for problem in problems:
            print(problem, file=sys.stderr)
        return 1 if problems else 0
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
