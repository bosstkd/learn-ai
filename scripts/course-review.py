#!/usr/bin/env python3
"""Registre de relecture des cours (backend/src/main/resources/course-reviews.json).

Commandes :
  status                      état de chaque cours : type de relecture (human / ai-assisted), à jour ou non
  record <courseId>... --reviewer NOM --kind human|ai-assisted --notes TEXTE [--date AAAA-MM-JJ] [--append-notes]
         [--sheet FICHE.md]   inscrit la relecture de la version ACTUELLE du cours, de son examen et de ses
                              flashcards rédigées (flashcards/<courseId>.json, facultatif) (empreintes SHA-256, date,
                              relecteur, six points vérifiés, questions de l'examen, cartes rédigées) ;
                              --kind human EXIGE --sheet : la fiche de relecture remplie (voir « sheet ») de CETTE
                              version, toutes cases cochées « [x] » (story #95 : chaque affirmation vrai/faux et
                              chaque lien question -> section confirmés un par un ; story #98 : aussi chaque point
                              clé et chaque flashcard rédigée ; inscrits dans « humanConfirmations ») ; avec
                              plusieurs cours, --sheet désigne un DOSSIER de fiches
  check [--require-human]     code 1 si une entrée manque ou n'est plus à jour ; avec --require-human (diffusion
                              publique), aussi si un cours n'a pas été relu par un humain ou si ses affirmations
                              vrai/faux, ses liens question -> section, ses points clés et ses flashcards rédigées
                              n'ont pas tous été confirmés
  sheet --items [<courseId>...] [--out DOSSIER]
                              story #99 : UNE fiche (items.md) des affirmations vrai/faux et des liens question ->
                              section pas encore confirmés, une case par élément, portant son empreinte
  confirm --sheet FICHE --reviewer NOM [--date AAAA-MM-JJ]
                              story #99 : inscrit dans « itemConfirmations » chaque élément COCHÉ de la fiche
                              « sheet --items » (confirmation partielle possible) ; un élément reste confirmé tant
                              que son contenu (empreinte) ne change pas, indépendamment du reste du cours
  sheet [<courseId>...] [--out DOSSIER] [--pending]
                              fiche de relecture Markdown par cours pour l'expert humain (défaut : review-sheets/,
                              ignoré par git) : empreintes de la version relue, les six points, puis CHAQUE question
                              de l'examen (options, bonne réponse, explication) avec ses cases à cocher, CHAQUE
                              point clé (« ### Key takeaways ») de chaque section avec sa case, CHAQUE flashcard
                              rédigée avec sa case, et la
                              commande « record --kind human » à lancer une fois la relecture faite ; --pending :
                              seulement les cours sans relecture humaine à jour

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
CHECK_HELP = {
    "english": "British English, spelling, grammar, clear and consistent tone",
    "technical-accuracy": "definitions, formulas and runnable code examples are correct",
    "fit-with-summary": "the content matches the course summary and its place in the roadmap",
    "anchoring": "key terms in bold, Key takeaways section with self-check questions",
    "exam": "every question below has been reviewed one by one",
    "originality": "original text, no copied material",
}
SHORT_ANSWER_CHECKS = [
    "Only one answer fits the prompt, and the prompt does not give it away",
    "Every accepted answer is correct; usual variants are listed (case, quotes and a final full stop are ignored)",
    "The explanation is exact and consistent with the course",
]
TRUE_FALSE_CHECKS = [
    "The statement is unambiguously true or false, with no trick wording",
    "The answer marked correct (True or False) is right",
    "The explanation is exact and consistent with the course",
]
QUESTION_CHECKS = [
    "The answer marked correct is the only correct one",
    "Every distractor is wrong but plausible (a real learner mistake), of comparable length",
    "No option depends on its position (options are shuffled)",
    "The explanation is exact and consistent with the course",
]
# Story #94 : chaque point clé (encadré « ### Key takeaways » de chaque section) est relu un par un.
TAKEAWAY_CHECK = "Exact, consistent with the section, and worth remembering on its own"
TAKEAWAYS_HEADING = "### Key takeaways"
# Story #98 : flashcards rédigées (backend/src/main/resources/flashcards/<courseId>.json), relues une par une.
FLASHCARD_CHECK = "Correct, answerable from the course, the back answers the front exactly, in British English"
# Éléments à confirmer un par un par l'expert humain (clés de « humanConfirmations »), dans l'ordre d'affichage.
CONFIRMATIONS = ("trueFalseStatements", "sectionLinks", "keyTakeaways", "authoredFlashcards")
# Story #39 : la correction d'une question ratée renvoie vers une section du cours.
SECTION_CHECK = "The linked course section is the one that teaches this notion"
KINDS = ("human", "ai-assisted")
# Story #99 : confirmations élément par élément (fiche « sheet --items », commande « confirm »).
ITEM_KINDS = {"tf": "trueFalseStatements", "link": "sectionLinks"}
ITEM_CHECKS = {
    "tf": "Unambiguously true or false, the answer marked correct is right, the explanation is exact",
    "link": SECTION_CHECK,
}
ITEM_TOKEN = re.compile(r"\{(tf|link):([a-z0-9-]+):([A-Za-z0-9_-]+):([0-9a-f]{64})\}")
# Un relecteur humain est nommé : pas de mention d'une IA (« IA », « AI », « assistée »...).
AI_MENTION = re.compile(r"\b(IA|AI|assist[ée]e?|assisted|LLM|GPT|Claude)\b", re.IGNORECASE)


def section_titles(path):
    """Titres des sections « ## » du cours, dans l'ordre (hors blocs de code), comme CourseMarkdown.split."""
    titles, fence = [], False
    if not path.exists():
        return titles
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("```"):
            fence = not fence
        elif not fence and line.startswith("## "):
            titles.append(line[3:].strip())
    return titles


def key_takeaways(path):
    """(titre de section, [points clés]) de chaque section « ## », comme CourseMarkdown.keyTakeaways : points de
    la liste qui suit « ### Key takeaways » (« - » ou « 1. »), une ligne indentée prolongeant le point."""
    sections, fence, current, points = [], False, None, None
    if not path.exists():
        return sections
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("```"):
            fence = not fence
            continue
        if fence:
            continue
        if line.startswith("## "):
            current, points = (line[3:].strip(), []), None
            sections.append(current)
        elif current is not None and line.strip() == TAKEAWAYS_HEADING:
            points = current[1]
        elif points is not None and line.strip():
            item = re.match(r"^(?:-|\d+\.)\s+(.*)$", line)
            if item:
                points.append(item.group(1).strip())
            elif line[:1].isspace() and points:
                points[-1] += " " + line.strip()
    return sections


CHECKBOX = re.compile(r"^- \[( |x|X)\] ")


def checkbox_lines(text):
    """Lignes à cocher d'une fiche, normalisées « - [ ] … » (cochées ou non), dans l'ordre."""
    return [CHECKBOX.sub("- [ ] ", line.rstrip()) for line in text.splitlines() if CHECKBOX.match(line)]


def text_sha256(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def item_sha256(kind, question, titles):
    """Empreinte d'un élément à confirmer (même calcul que CourseReviewRegisterTest.itemSha256) :
    vrai/faux = énoncé, réponse, explication ; lien = énoncé, numéro et titre de la section liée."""
    if kind == "tf":
        return text_sha256("true-false\n" + question["prompt"] + "\n" + question["correctOptionId"] + "\n"
                           + question["explanation"])
    order = question["section"]
    title = titles[order - 1] if 0 < order <= len(titles) else ""
    return text_sha256("section-link\n" + question["prompt"] + "\n" + str(order) + "\n" + title)


def sha256(path):
    text = path.read_text(encoding="utf-8").replace("\r\n", "\n")
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


class Register:
    def __init__(self, root):
        self.root = Path(root)
        self.courses = self.root / "backend/src/main/resources/courses"
        self.exams = self.root / "backend/src/main/resources/exams"
        self.flashcards = self.root / "backend/src/main/resources/flashcards"
        self.file = self.root / "backend/src/main/resources/course-reviews.json"
        self.data = json.loads(self.file.read_text(encoding="utf-8"))

    def course_ids(self):
        return sorted(p.stem for p in self.courses.glob("*.md"))

    def current(self, course_id):
        exam = self.exams / f"{course_id}.json"
        questions = [q["id"] for q in json.loads(exam.read_text(encoding="utf-8"))["questions"]]
        return sha256(self.courses / f"{course_id}.md"), sha256(exam), questions

    def authored(self, course_id):
        """(empreinte, cartes) des flashcards rédigées du cours ; (None, []) sans fichier."""
        path = self.flashcards / f"{course_id}.json"
        if not path.exists():
            return None, []
        return sha256(path), json.loads(path.read_text(encoding="utf-8")).get("cards", [])

    def state(self, course_id):
        entry = self.data["courses"].get(course_id)
        if entry is None:
            return "missing", None
        course, exam, questions = self.current(course_id)
        cards_sha, cards = self.authored(course_id)
        up_to_date = (entry.get("courseSha256") == course and entry.get("examSha256") == exam
                      and sorted(entry.get("examQuestionsReviewed", [])) == sorted(questions)
                      and entry.get("flashcardsSha256") == cards_sha
                      and sorted(entry.get("flashcardsReviewed", [])) == sorted(c["id"] for c in cards))
        return ("up-to-date" if up_to_date else "stale"), entry.get("reviewerKind", "?")

    def exam(self, course_id):
        return json.loads((self.exams / f"{course_id}.json").read_text(encoding="utf-8"))

    def to_confirm(self, course_id):
        """Éléments qu'un expert humain doit confirmer un par un : affirmations vrai/faux, liens question -> section,
        points clés (« s<section>.<n> ») et flashcards rédigées (identifiants des cartes)."""
        questions = self.exam(course_id)["questions"]
        takeaways = key_takeaways(self.courses / f"{course_id}.md")
        return {
            "trueFalseStatements": [q["id"] for q in questions if q.get("type") == "TRUE_FALSE"],
            "sectionLinks": [q["id"] for q in questions if q.get("section") is not None],
            "keyTakeaways": [f"s{number}.{index}" for number, (_, points) in enumerate(takeaways, 1)
                             for index in range(1, len(points) + 1)],
            "authoredFlashcards": [c["id"] for c in self.authored(course_id)[1]],
        }

    def items(self, course_id):
        """Éléments confirmables un par un (story #99) : {(kind, questionId): (empreinte, question)}."""
        titles = section_titles(self.courses / f"{course_id}.md")
        found = {}
        for q in self.exam(course_id)["questions"]:
            if q.get("type") == "TRUE_FALSE":
                found[("tf", q["id"])] = (item_sha256("tf", q, titles), q)
            if q.get("section") is not None:
                found[("link", q["id"])] = (item_sha256("link", q, titles), q)
        return found

    def unconfirmed(self, course_id):
        """Éléments pas encore confirmés par un humain, par clé de CONFIRMATIONS : la relecture humaine complète et
        à jour du cours confirme tout ; sinon, une confirmation élément par élément (« itemConfirmations ») dont
        l'empreinte est celle du contenu actuel confirme l'affirmation vrai/faux ou le lien."""
        entry = self.data["courses"].get(course_id) or {}
        expected = self.to_confirm(course_id)
        state, kind = self.state(course_id)
        given = (entry.get("humanConfirmations") or {}) if (state, kind) == ("up-to-date", "human") else {}
        items = self.items(course_id)
        by_item = entry.get("itemConfirmations") or {}
        left = {}
        for key, ids in expected.items():
            done = set(given.get(key, []))
            kind_code = next((k for k, v in ITEM_KINDS.items() if v == key), None)
            if kind_code is not None:
                for qid, confirmation in (by_item.get(key) or {}).items():
                    current = items.get((kind_code, qid))
                    if current is not None and confirmation.get("sha256") == current[0]:
                        done.add(qid)
            left[key] = [i for i in ids if i not in done]
        return left

    def confirmed(self, course_id):
        """Vrai si les affirmations vrai/faux, les liens, les points clés et les flashcards rédigées sont TOUS
        confirmés par un humain (relecture complète, ou élément par élément pour vrai/faux et liens)."""
        entry = self.data["courses"].get(course_id) or {}
        given = entry.get("humanConfirmations") or {}
        if all(sorted(given.get(k, [])) == sorted(v) for k, v in self.to_confirm(course_id).items()):
            return True
        return not any(self.unconfirmed(course_id).values())

    def items_sheet(self, course_ids):
        """Fiche unique (story #99) des affirmations vrai/faux et des liens question -> section pas encore
        confirmés : une case par élément, avec son empreinte ; cochez ce que vous avez vérifié (partiel possible)."""
        lines = ["# Review sheet: true/false statements and question-to-section links", "",
                 "Tick `- [x]` each item you have checked; leave the others unticked (they stay pending).",
                 "Each box carries the fingerprint of the item: if the item changes, its confirmation is no longer",
                 "valid and it comes back here. Record the ticked items with:", "",
                 "```bash",
                 "python3 scripts/course-review.py confirm --sheet review-sheets/items.md --reviewer \"<your name>\"",
                 "```", ""]
        total = 0
        for course_id in course_ids:
            left = self.unconfirmed(course_id)
            items = self.items(course_id)
            titles = section_titles(self.courses / f"{course_id}.md")
            pending = [("tf", qid) for qid in left["trueFalseStatements"]] + \
                      [("link", qid) for qid in left["sectionLinks"]]
            if not pending:
                continue
            lines += [f"## {course_id}", ""]
            for kind, qid in pending:
                sha, q = items[(kind, qid)]
                total += 1
                if kind == "tf":
                    lines += [f"### True/false `{qid}`", "", f"Statement: {q['prompt']}", "",
                              f"Correct answer: **{q['correctOptionId'].capitalize()}**", "",
                              f"Explanation: {q['explanation']}", ""]
                else:
                    order = q["section"]
                    title = titles[order - 1] if 0 < order <= len(titles) else "MISSING SECTION"
                    lines += [f"### Link `{qid}`", "", f"Question: {q['prompt']}", "",
                              f"Linked course section: {order}. {title}", ""]
                lines += [f"- [ ] {ITEM_CHECKS[kind]} {{{kind}:{course_id}:{qid}:{sha}}}", ""]
        lines.insert(2, f"{total} item(s) awaiting a human confirmation.")
        lines.insert(3, "")
        return "\n".join(lines)

    def confirm_items(self, text, reviewer, date):
        """Inscrit les éléments COCHÉS de la fiche « sheet --items » ; refuse un élément modifié depuis la fiche."""
        if not reviewer.strip() or AI_MENTION.search(reviewer):
            raise SystemExit("--reviewer must name the human reviewer (no AI mention).")
        confirmed = 0
        for line in text.splitlines():
            if not re.match(r"^- \[(x|X)\] ", line):
                continue
            token = ITEM_TOKEN.search(line)
            if token is None:
                raise SystemExit(f"Ticked line without an item fingerprint: {line}")
            kind, course_id, qid, sha = token.groups()
            if course_id not in self.course_ids():
                raise SystemExit(f"Unknown course: {course_id}")
            current = self.items(course_id).get((kind, qid))
            if current is None or current[0] != sha:
                raise SystemExit(f"{course_id}/{qid}: changed since the sheet was written "
                                 "(regenerate it with « sheet --items » and check it again).")
            entry = self.data["courses"].setdefault(course_id, {})
            group = entry.setdefault("itemConfirmations", {}).setdefault(ITEM_KINDS[kind], {})
            group[qid] = {"sha256": sha, "reviewer": reviewer.strip(), "confirmedAt": date}
            confirmed += 1
        return confirmed

    def verify_sheet(self, course_id, text):
        """Fiche remplie par l'expert : version actuelle, aucune case oubliée, toutes les cases de la fiche."""
        course, exam, _ = self.current(course_id)
        cards_sha = self.authored(course_id)[0]
        if course not in text or exam not in text or (cards_sha is not None and cards_sha not in text):
            raise SystemExit(f"{course_id}: the sheet is not the one of the current version "
                             "(regenerate it with « sheet » and review again).")
        unticked = [line for line in text.splitlines() if line.startswith("- [ ] ")]
        if unticked:
            raise SystemExit(f"{course_id}: {len(unticked)} box(es) not ticked in the sheet, first: {unticked[0]}")
        expected, given = checkbox_lines(self.sheet(course_id)), checkbox_lines(text)
        position = 0
        for line in expected:
            try:
                position = given.index(line, position) + 1
            except ValueError:
                raise SystemExit(f"{course_id}: box missing from the sheet: {line}")

    def undeclared_removals(self, course_id, retire=()):
        """Questions relues dans la version précédente qui ont disparu de l'examen sans être déclarées : ni ancien
        identifiant (formerIds) d'une question actuelle, ni retrait explicite (--retire, ou retrait déjà inscrit).
        Un renommage non déclaré ferait perdre l'historique de révision de la flashcard (story #100)."""
        entry = self.data["courses"].get(course_id) or {}
        questions = self.exam(course_id)["questions"]
        current = {q["id"] for q in questions}
        former = {old for q in questions for old in q.get("formerIds", [])}
        allowed = former | set(retire) | set(entry.get("retiredQuestionIds", []))
        return sorted(set(entry.get("examQuestionsReviewed", [])) - current - allowed)

    def record(self, course_id, reviewer, kind, notes, date, append=False, sheet=None, retire=()):
        if course_id not in self.course_ids():
            raise SystemExit(f"Unknown course: {course_id}")
        undeclared = self.undeclared_removals(course_id, retire)
        if undeclared:
            raise SystemExit(f"{course_id}: question(s) {', '.join(undeclared)} removed from the exam. Renamed? Add "
                             "the former id to \"formerIds\" of the renamed question (keeps the learners' flashcard "
                             "history). Really removed? Pass --retire " + ",".join(undeclared) + ".")
        if not reviewer.strip() or not notes.strip():
            raise SystemExit("--reviewer and --notes are required.")
        if kind not in KINDS:
            raise SystemExit(f"--kind must be one of {KINDS}")
        if kind == "human" and AI_MENTION.search(reviewer):
            raise SystemExit("A human review names the human reviewer (no AI mention in --reviewer).")
        if kind == "human":
            if sheet is None:
                raise SystemExit("A human review requires --sheet: the review sheet of the current version, "
                                 "every box ticked (python3 scripts/course-review.py sheet " + course_id + ").")
            self.verify_sheet(course_id, Path(sheet).read_text(encoding="utf-8"))
        course, exam, questions = self.current(course_id)
        cards_sha, cards = self.authored(course_id)
        previous_entry = self.data["courses"].get(course_id, {})
        current_ids = set(questions)
        retired = sorted((set(previous_entry.get("retiredQuestionIds", [])) | set(retire)) - current_ids)
        previous = previous_entry.get("notes", "")
        item_confirmations = self.data["courses"].get(course_id, {}).get("itemConfirmations")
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
        if retired:
            self.data["courses"][course_id]["retiredQuestionIds"] = retired
        if cards_sha is not None:
            self.data["courses"][course_id]["flashcardsSha256"] = cards_sha
            self.data["courses"][course_id]["flashcardsReviewed"] = [c["id"] for c in cards]
        if kind == "human":
            self.data["courses"][course_id]["humanConfirmations"] = self.to_confirm(course_id)
        if item_confirmations:
            self.data["courses"][course_id]["itemConfirmations"] = item_confirmations

    def sheet(self, course_id):
        """Fiche de relecture (Markdown) de la version actuelle du cours et de son examen."""
        course, exam_sha, questions = self.current(course_id)
        exam = self.exam(course_id)
        state, kind = self.state(course_id)
        confirm = self.to_confirm(course_id)
        titles = section_titles(self.courses / f"{course_id}.md")
        cards_sha, cards = self.authored(course_id)
        lines = [
            f"# Review sheet: {course_id}",
            "",
            f"- Course file: `backend/src/main/resources/courses/{course_id}.md` (SHA-256 `{course}`)",
            f"- Exam file: `backend/src/main/resources/exams/{course_id}.json` (SHA-256 `{exam_sha}`)",
        ]
        if cards_sha is not None:
            lines.append(f"- Authored flashcards: `backend/src/main/resources/flashcards/{course_id}.json` "
                         f"(SHA-256 `{cards_sha}`)")
        lines += [
            f"- Current register entry: {state} ({kind or 'none'})",
            f"- Exam bank: {len(questions)} questions (5 are drawn at each attempt, with at least one short answer and one true/false statement)",
            f"- To confirm one by one: {len(confirm['trueFalseStatements'])} true/false statement(s) and "
            f"{len(confirm['sectionLinks'])} question-to-section link(s) (proposed automatically, never confirmed by a human), "
            f"{len(confirm['keyTakeaways'])} key takeaway(s) and {len(confirm['authoredFlashcards'])} authored flashcard(s)",
            "",
            "Tick every box as `- [x]` (comments may be added). The ticked sheet is required to record the review.",
            "",
            "## Course checklist",
            "",
        ]
        lines += [f"- [ ] {item}: {CHECK_HELP[item]}" for item in CHECKLIST]
        takeaways = key_takeaways(self.courses / f"{course_id}.md")
        count = sum(len(points) for _, points in takeaways)
        lines += ["", "## Key takeaways", "",
                  f"{count} key takeaways close the sections of this course. Check each one: {TAKEAWAY_CHECK}.", ""]
        for number, (title, points) in enumerate(takeaways, 1):
            lines += [f"### Section {number}. {title}", ""]
            lines += [f"- [ ] {point}" for point in points] or ["- (no key takeaways)"]
            lines.append("")
        if cards:
            lines += ["## Authored flashcards", "",
                      f"{len(cards)} flashcards written for this course, in addition to the cards drawn from the exam "
                      f"questions. Check each one: {FLASHCARD_CHECK}.", ""]
            for card in cards:
                lines += [f"### Card `{card['id']}`", "", f"Front: {card['front']}", "", f"Back: {card['back']}", ""]
                if card.get("explanation"):
                    lines += [f"Explanation: {card['explanation']}", ""]
                lines += [f"- [ ] {FLASHCARD_CHECK}", ""]
        lines += ["## Exam questions", ""]
        for number, q in enumerate(exam["questions"], 1):
            lines += [f"### {number}. `{q['id']}`: {q['prompt']}", ""]
            short = q.get("type") == "SHORT_ANSWER"
            true_false = q.get("type") == "TRUE_FALSE"
            if short:
                lines.append("Short answer. Accepted: " + ", ".join(f"`{a}`" for a in q["acceptedAnswers"]))
            if true_false:
                lines.append(f"True or false. Correct answer: **{q['correctOptionId'].capitalize()}**")
            for o in q.get("options") or []:
                mark = "**correct**" if o["id"] == q["correctOptionId"] else "distractor"
                lines.append(f"- {o['id']}) {o['label']} ({mark})")
            lines += ["", f"Explanation: {q['explanation']}", ""]
            if q.get("section") is not None:
                title = titles[q["section"] - 1] if 0 < q["section"] <= len(titles) else "MISSING SECTION"
                lines += [f"Course section linked in the correction: {q['section']}. {title}", ""]
            lines += [f"- [ ] {item}" for item in (SHORT_ANSWER_CHECKS if short
                                                         else TRUE_FALSE_CHECKS if true_false else QUESTION_CHECKS)]
            if q.get("section") is not None:
                lines.append(f"- [ ] {SECTION_CHECK}")
            lines += ["- Comments:", ""]
        lines += [
            "## Recording the review",
            "",
            "Once every box is ticked (and the files corrected if needed, which changes their SHA-256: then",
            "regenerate the sheet and review the changes again), run:",
            "",
            "```bash",
            f"python3 scripts/course-review.py record {course_id} --kind human --reviewer \"<your name>\" "
            f"--notes \"<what you checked and corrected>\" --sheet review-sheets/{course_id}.md",
            "```",
            "",
        ]
        return "\n".join(lines)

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
    rec.add_argument("--retire", default="",
                     help="identifiants (séparés par des virgules) des questions VRAIMENT retirées de l'examen "
                          "(sinon une question disparue doit être déclarée dans formerIds de la question renommée)")
    rec.add_argument("--sheet", default=None,
                     help="fiche de relecture remplie (toutes cases cochées), exigée pour --kind human ; "
                          "dossier de fiches <courseId>.md avec plusieurs cours")
    chk = sub.add_parser("check")
    chk.add_argument("--require-human", action="store_true")
    sht = sub.add_parser("sheet")
    sht.add_argument("course_ids", nargs="*")
    sht.add_argument("--out", default=None, help="dossier de sortie (défaut : <dépôt>/review-sheets)")
    sht.add_argument("--items", action="store_true", help="une seule fiche (items.md) des vrai/faux et liens à confirmer un par un")
    cnf = sub.add_parser("confirm")
    cnf.add_argument("--sheet", required=True)
    cnf.add_argument("--reviewer", required=True)
    cnf.add_argument("--date", default=datetime.date.today().isoformat())
    sht.add_argument("--pending", action="store_true", help="seulement les cours sans relecture humaine à jour (ou sans confirmation des vrai/faux, des liens, des points clés et des flashcards)")
    args = parser.parse_args(argv)

    register = Register(args.root)
    if args.command == "sheet":
        ids = args.course_ids or register.course_ids()
        for course_id in ids:
            if course_id not in register.course_ids():
                raise SystemExit(f"Unknown course: {course_id}")
        if args.pending:
            ids = [c for c in ids
                   if register.state(c) != ("up-to-date", "human") or not register.confirmed(c)]
        out = Path(args.out) if args.out else Path(args.root) / "review-sheets"
        out.mkdir(parents=True, exist_ok=True)
        if args.items:
            (out / "items.md").write_text(register.items_sheet(ids), encoding="utf-8")
            print(f"Item review sheet written to {out / 'items.md'}.")
            return 0
        for course_id in ids:
            (out / f"{course_id}.md").write_text(register.sheet(course_id), encoding="utf-8")
        print(f"{len(ids)} review sheet(s) written to {out}.")
        return 0
    if args.command == "confirm":
        count = register.confirm_items(Path(args.sheet).read_text(encoding="utf-8"), args.reviewer, args.date)
        register.save()
        print(f"{count} item(s) confirmed by {args.reviewer.strip()}.")
        return 0
    if args.command == "record":
        for course_id in args.course_ids:
            sheet = args.sheet
            if sheet is not None and Path(sheet).is_dir():
                sheet = str(Path(sheet) / f"{course_id}.md")
            retire = [r.strip() for r in args.retire.split(",") if r.strip()]
            register.record(course_id, args.reviewer, args.kind, args.notes, args.date, args.append_notes, sheet,
                            retire)
            print(f"{course_id}: {args.kind} review recorded ({args.date}, {args.reviewer.strip()}).")
        register.save()
        return 0

    problems = []
    human = 0
    pending = {key: 0 for key in CONFIRMATIONS}
    for course_id in register.course_ids():
        state, kind = register.state(course_id)
        human += kind == "human" and state == "up-to-date"
        if not (kind == "human" and state == "up-to-date" and register.confirmed(course_id)):
            for key, ids in register.unconfirmed(course_id).items():
                pending[key] += len(ids)
        if args.command == "status":
            print(f"{course_id:32} {state:11} {kind}")
        if state != "up-to-date":
            problems.append(f"{course_id}: review {state}")
            undeclared = register.undeclared_removals(course_id)
            if undeclared:
                problems.append(f"{course_id}: question(s) {', '.join(undeclared)} removed without formerIds "
                                "(renamed?) nor --retire")
        elif args.command == "check" and args.require_human and kind != "human":
            problems.append(f"{course_id}: awaiting a human review (current: {kind})")
        elif args.command == "check" and args.require_human and not register.confirmed(course_id):
            problems.append(f"{course_id}: true/false statements, question-to-section links, key takeaways or "
                            "authored flashcards not confirmed by the human review (record it again with --sheet)")
    total = len(register.course_ids())
    print(f"{human}/{total} course(s) reviewed by a human in their current version.")
    print(f"Awaiting a human confirmation: {pending['trueFalseStatements']} true/false statement(s), "
          f"{pending['sectionLinks']} question-to-section link(s), {pending['keyTakeaways']} key takeaway(s), "
          f"{pending['authoredFlashcards']} authored flashcard(s).")
    if args.command == "check":
        for problem in problems:
            print(problem, file=sys.stderr)
        return 1 if problems else 0
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
