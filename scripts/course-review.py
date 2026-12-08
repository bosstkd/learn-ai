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
  check [--require-human] [--strict-triage]
                              code 1 si une entrée manque ou n'est plus à jour ; rapport de tri versionné (ou, story
                              #105, rapport des difficultés des exemples de code) périmé =
                              avertissement (les tests du backend le régénèrent ; échec avec --strict-triage, CI) ;
                              avec --require-human (diffusion
                              publique), aussi si un cours n'a pas été relu par un humain ou si ses affirmations
                              vrai/faux, ses liens question -> section, ses points clés et ses flashcards rédigées
                              n'ont pas tous été confirmés
  sheet --items [<courseId>...] [--out DOSSIER] [--limit N] [--triage RAPPORT]
                              story #99 : UNE fiche (items.md) des affirmations vrai/faux et des liens question ->
                              section pas encore confirmés, une case par élément, portant son empreinte ; story #101 :
                              liens les plus DOUTEUX d'abord (rapport de tri écrit par ExamQualityTest : proximité
                              de sens et termes communs, section la plus proche ; story #102 : rapport VERSIONNÉ
                              backend/src/test/resources/section-link-triage.json, lu sans build, et
                              backend/target/section-link-triage.json s'il existe ; un lien absent du rapport ou
                              modifié depuis est ESTIMÉ ici par les termes communs), --limit N = lot des N éléments
                              prioritaires ; story #105 : aussi les points clés (kt) et les flashcards rédigées
                              (card), confirmables un par un ; story #111 : aussi les questions de rappel (recall)
  confirm --sheet FICHE --reviewer NOM [--date AAAA-MM-JJ]
                              (story #103 : FICHE peut aussi être expert-confirmations.md, téléchargée depuis l'écran
                              Admin où l'expert a confirmé les éléments en ligne)
                              story #99 : inscrit dans « itemConfirmations » chaque élément COCHÉ de la fiche
                              « sheet --items » (confirmation partielle possible) ; un élément reste confirmé tant
                              que son contenu (empreinte) ne change pas, indépendamment du reste du cours
  sheet [<courseId>...] [--out DOSSIER] [--pending]
                              fiche de relecture Markdown par cours pour l'expert humain (défaut : review-sheets/,
                              ignoré par git) : empreintes de la version relue, les six points, puis CHAQUE question
                              de l'examen (options, bonne réponse, explication) avec ses cases à cocher, CHAQUE
                              point clé (« ### Key takeaways ») de chaque section avec sa case, CHAQUE flashcard
                              rédigée avec sa case, story #105 : la difficulté de pratique de CHAQUE exemple de code
                              (rapport versionné backend/src/test/resources/practice-difficulty.json) avec une case
                              par difficulté DÉDUITE (l'expert confirme ou annote difficulty=), et la
                              commande « record --kind human » à lancer une fois la relecture faite ; --pending :
                              seulement les cours sans relecture humaine à jour

  adopt --edits EXPORT.json [--date AAAA-MM-JJ]
                              story #101 : reporte dans les fichiers d'examen relus les questions MODIFIÉES (ou
                              saisies) EN BASE, listées par l'endpoint d'exploitation /actuator/examedits (copie du
                              JSON) : une question n'est remplacée que si le fichier contient encore la version de
                              base (sinon refus, rien n'est écrit) ; chaque correction reportée est TRACÉE dans
                              l'entrée du cours (« databaseEdits ») et le cours redevient à relire (« record »)
  adopt-recall --edits recall-edits.json [--date AAAA-MM-JJ]
                              story #121 : reporte dans recall/<courseId>.json les banques de RAPPEL modifiées ou
                              créées EN LIGNE (export « recall-edits.json » de l'écran Admin, GET
                              /api/admin/recall/edits) : banque remplacée seulement si le fichier contient encore la
                              version dont la modification est partie (créée si le cours n'a pas de fichier) ; sinon
                              refus, rien n'est écrit ; tracé (« recallDatabaseEdits ») ; puis « record »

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
# Story #41 : résumé de la leçon (3 à 5 points) dans le préambule du cours, relu point par point dans la fiche.
SUMMARY_HEADING = "### Lesson summary"
SUMMARY_CHECK = ("essential idea of the whole lesson, correct, consistent with the sections and with the exam, "
                 "in British English")
# Story #98 : flashcards rédigées (backend/src/main/resources/flashcards/<courseId>.json), relues une par une.
FLASHCARD_CHECK = "Correct, answerable from the course, the back answers the front exactly, in British English"
# Story #110 : banque de RAPPEL de fin de section (recall/<courseId>.json), séparée de l'examen, relue avec le cours.
RECALL_CHECKS = ("Answerable from its section alone (just read by the learner), single correct answer",
                 "Distinct from every exam question (the exam stays a test on unseen questions)",
                 "Plausible distractors, no positional option, explanation correct, in British English")
# Éléments à confirmer un par un par l'expert humain (clés de « humanConfirmations »), dans l'ordre d'affichage.
CONFIRMATIONS = ("trueFalseStatements", "sectionLinks", "keyTakeaways", "authoredFlashcards", "recallQuestions")
# Story #39 : la correction d'une question ratée renvoie vers une section du cours.
SECTION_CHECK = "The linked course section is the one that teaches this notion"
KINDS = ("human", "ai-assisted")
# Story #99 : confirmations élément par élément (fiche « sheet --items », commande « confirm »).
# Story #105 : aussi les points clés (« kt », identifiant s<section>.<n>) et les flashcards rédigées (« card »).
# Story #111 : aussi chaque question de RAPPEL de fin de section (« recall »).
ITEM_KINDS = {"tf": "trueFalseStatements", "link": "sectionLinks", "kt": "keyTakeaways", "card": "authoredFlashcards",
              "recall": "recallQuestions"}
ITEM_CHECKS = {
    "tf": "Unambiguously true or false, the answer marked correct is right, the explanation is exact",
    "link": SECTION_CHECK,
    "kt": TAKEAWAY_CHECK,
    "card": FLASHCARD_CHECK,
    "recall": "Answerable from its section alone, single correct answer, distinct from the exam, plausible "
              "distractors, explanation correct, in British English",
}
ITEM_TOKEN = re.compile(r"\{(tf|link|kt|card|recall):([a-z0-9-]+):([A-Za-z0-9_.-]+):([0-9a-f]{64})\}")
# Story #105 : difficulté de pratique de chaque exemple de code, écrite par PracticeDifficultyReportTest (versionné) ;
# la fiche de chaque cours demande à l'expert de confirmer chaque difficulté DÉDUITE (sinon : difficulty=...).
DIFFICULTY_REPORT = "backend/src/test/resources/practice-difficulty.json"
DIFFICULTY_CHECK = "otherwise add `difficulty=easy|normal|hard` to the opening line of the block"
DIFFICULTY_REASONS = {
    "control-flow": "control flow",
    "definition": "function or class definition",
    "nesting": "nesting of two levels or more",
    "advanced-construct": "decorator, generator, async code or comprehension",
    "many-structures": "six structures or more",
    "concept:linear-algebra": "linear algebra notion",
    "concept:autodiff": "automatic differentiation notion",
    "concept:probability": "numerically delicate probability notion",
    "concept:functional": "functional programming notion",
    "concept:recursion": "recursion",
}
NON_PRACTICE_LANGUAGES = {"", "text", "txt", "plaintext", "output"}
FENCE_INFO = re.compile(r"^\s{0,3}(`{3,}|~{3,})\s*([^\s`{]*)(.*)$")
# Un relecteur humain est nommé : pas de mention d'une IA (« IA », « AI », « assistée »...).
AI_MENTION = re.compile(r"\b(IA|AI|assist[ée]e?|assisted|LLM|GPT|Claude)\b", re.IGNORECASE)


# Story #102 : estimation des termes communs (même calcul que le test Java SectionRelevance), pour classer un lien
# absent du rapport de tri ou modifié depuis.
WORD = re.compile(r"[a-z][a-z0-9_]+")
STOP = set(("the a an and or of to in is are be was were for on with as by"
            " that this it its from at which what when how why does do not no can will would should could than"
            " then into each their they them there these those more most such only also but if so very use used"
            " using uses one two three your you we our has have had any all some other").split())
SUFFIXES = ("ization", "isation", "ations", "ation", "ings", "ing", "ies", "es", "ed", "ly", "s")
TRIAGE_REPORTS = ("backend/target/section-link-triage.json", "backend/src/test/resources/section-link-triage.json")
SHIPPED_TRIAGE = TRIAGE_REPORTS[1]


def stem(word):
    for suffix in SUFFIXES:
        if word.endswith(suffix) and len(word) - len(suffix) >= 4:
            return word[:-len(suffix)]
    return word


def terms(text):
    return {stem(w) for w in WORD.findall(text.lower()) if len(w) >= 4 and w not in STOP}


def question_terms(q):
    if q.get("type") == "SHORT_ANSWER":
        answer = " ".join(q.get("acceptedAnswers", []))
    elif q.get("type") == "TRUE_FALSE":
        answer = ""
    else:
        answer = next((o["label"] for o in q.get("options", []) if o.get("id") == q.get("correctOptionId")), "")
    return terms(q.get("prompt", "") + " " + answer + " " + q.get("explanation", ""))


def section_texts(path):
    """Texte (titre compris) de chaque section « ## » du cours, découpé comme section_titles."""
    texts, fence = [], False
    if not path.exists():
        return texts
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("```"):
            fence = not fence
        if not fence and line.startswith("## "):
            texts.append([line[3:].strip()])
        elif texts:
            texts[-1].append(line)
    return ["\n".join(t) for t in texts]


def shared_terms_estimate(question, texts):
    """(part des termes communs de la section liée rapportée à la meilleure section, section la plus proche)."""
    wanted = question_terms(question)
    scores = [len(terms(t) & wanted) for t in texts]
    best = max(scores, default=0)
    order = question.get("section") or 0
    linked = scores[order - 1] if 0 < order <= len(scores) else 0
    closest = scores.index(best) + 1 if scores else None
    return (round(linked / best, 3) if best > 0 else 0.0), closest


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


def lesson_summary(path):
    """Points du résumé de leçon (story #41), comme CourseMarkdown.lessonSummary : liste qui suit
    « ### Lesson summary » dans le préambule (avant la première section « ## »), ligne indentée = suite du point."""
    points, fence, inside = [], False, False
    if not path.exists():
        return points
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("```") or line.startswith("~~~"):
            fence = not fence
            continue
        if fence:
            continue
        if line.startswith("## "):
            break
        if line.strip() == SUMMARY_HEADING:
            inside = True
        elif inside and line.strip():
            item = re.match(r"^(?:[-*+]|\d+[.)])\s+(.*)$", line)
            if item:
                points.append(item.group(1).strip())
            elif line[:1].isspace() and points:
                points[-1] += " " + line.strip()
    return points


CHECKBOX = re.compile(r"^- \[( |x|X)\] ")


def checkbox_lines(text):
    """Lignes à cocher d'une fiche, normalisées « - [ ] … » (cochées ou non), dans l'ordre."""
    return [CHECKBOX.sub("- [ ] ", line.rstrip()) for line in text.splitlines() if CHECKBOX.match(line)]


def text_sha256(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def takeaway_sha256(title, point):
    """Empreinte d'un point clé (story #105, même calcul que CourseReviewRegisterTest.keyTakeawaySha256)."""
    return text_sha256("key-takeaway\n" + title + "\n" + point)


def card_sha256(card):
    """Empreinte d'une flashcard rédigée (story #105, même calcul que CourseReviewRegisterTest.authoredCardSha256)."""
    return text_sha256("authored-flashcard\n" + card["front"] + "\n" + card["back"] + "\n"
                       + (card.get("explanation") or ""))


def recall_sha256(q):
    """Empreinte d'une question de rappel (story #111, même calcul que CourseReviews.recallSha256) : section, type,
    énoncé, options (« id) label », aucune pour un vrai/faux), réponse juste, explication."""
    kind = q.get("type") or "CHOICE"
    options = [] if kind == "TRUE_FALSE" else [f"{o['id']}) {o['label']}" for o in q.get("options") or []]
    return text_sha256("recall-question\n" + str(q.get("section")) + "\n" + kind + "\n" + q["prompt"] + "\n"
                       + "\n".join(options) + "\n" + q["correctOptionId"] + "\n" + q["explanation"])


def code_examples(path):
    """(langage, lignes non vides) de chaque exemple de code à pratiquer, comme CourseMarkdown.codeExamples."""
    examples, fence, language, code = [], None, None, []
    if not path.exists():
        return examples
    for line in path.read_text(encoding="utf-8").replace("\r\n", "\n").split("\n"):
        match = FENCE_INFO.match(line)
        if fence is not None and match and match.group(2) == "" and match.group(3).strip() == "" \
                and match.group(1)[0] == fence[0] and len(match.group(1)) >= len(fence):
            if language not in NON_PRACTICE_LANGUAGES:
                examples.append((language, code))
            fence = None
        elif fence is not None:
            if line.strip():
                code.append(line)
        elif match:
            fence, language, code = match.group(1), match.group(2).lower(), []
    return examples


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


def normalized_question(q):
    """Question au format du fichier d'examen, valeurs par défaut retirées (comparaison base / fichier)."""
    if q is None:
        return None
    out = {k: v for k, v in q.items() if v is not None and v != []}
    if out.get("type") == "CHOICE":
        del out["type"]
    if out.get("type") in ("TRUE_FALSE", "SHORT_ANSWER"):
        out.pop("options", None)
    return out


# Story #121 : export des banques de rappel modifiées en ligne (RecallEdits.FORMAT côté Java).
RECALL_EDITS_FORMAT = "learnai-recall-edits/1"
RECALL_KEY_ORDER = ("id", "section", "type", "prompt", "options", "correctOptionId", "acceptedAnswers",
                    "explanation", "formerIds")


def recall_file_questions(questions):
    """Questions au format des fichiers de rappel (valeurs par défaut retirées, ordre des clés des fichiers)."""
    out = []
    for q in questions:
        n = normalized_question(q)
        if isinstance(n.get("options"), list):
            n["options"] = [{"id": o.get("id"), "label": o.get("label")} for o in n["options"]]
        ordered = {k: n[k] for k in RECALL_KEY_ORDER if k in n}
        ordered.update({k: v for k, v in n.items() if k not in ordered})
        out.append(ordered)
    return out


def normalized_bank(questions):
    """Banque comparable (fichier, version de base ou version en ligne)."""
    return [normalized_question(q) for q in recall_file_questions(questions)]


class Register:
    def __init__(self, root):
        self.root = Path(root)
        self.courses = self.root / "backend/src/main/resources/courses"
        self.exams = self.root / "backend/src/main/resources/exams"
        self.flashcards = self.root / "backend/src/main/resources/flashcards"
        self.recall = self.root / "backend/src/main/resources/recall"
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

    def recall_bank(self, course_id):
        """(empreinte, questions) de la banque de rappel du cours (story #110) ; (None, []) sans fichier."""
        path = self.recall / f"{course_id}.json"
        if not path.exists():
            return None, []
        return sha256(path), json.loads(path.read_text(encoding="utf-8")).get("questions", [])

    def state(self, course_id):
        entry = self.data["courses"].get(course_id)
        if entry is None:
            return "missing", None
        course, exam, questions = self.current(course_id)
        cards_sha, cards = self.authored(course_id)
        recall_sha, recall = self.recall_bank(course_id)
        up_to_date = (entry.get("courseSha256") == course and entry.get("examSha256") == exam
                      and sorted(entry.get("examQuestionsReviewed", [])) == sorted(questions)
                      and entry.get("flashcardsSha256") == cards_sha
                      and sorted(entry.get("flashcardsReviewed", [])) == sorted(c["id"] for c in cards)
                      and entry.get("recallSha256") == recall_sha
                      and sorted(entry.get("recallQuestionsReviewed", [])) == sorted(q["id"] for q in recall))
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
            "recallQuestions": [q["id"] for q in self.recall_bank(course_id)[1]],
        }

    def items(self, course_id):
        """Éléments confirmables un par un (story #99) : {(kind, identifiant): (empreinte, élément)} ; story #105 :
        aussi les points clés (« kt », s<section>.<n>, élément {section, title, point}) et les flashcards rédigées
        (« card », élément = la carte)."""
        titles = section_titles(self.courses / f"{course_id}.md")
        found = {}
        for q in self.exam(course_id)["questions"]:
            if q.get("type") == "TRUE_FALSE":
                found[("tf", q["id"])] = (item_sha256("tf", q, titles), q)
            if q.get("section") is not None:
                found[("link", q["id"])] = (item_sha256("link", q, titles), q)
        for number, (title, points) in enumerate(key_takeaways(self.courses / f"{course_id}.md"), 1):
            for index, point in enumerate(points, 1):
                found[("kt", f"s{number}.{index}")] = (takeaway_sha256(title, point),
                                                       {"section": number, "title": title, "point": point})
        for card in self.authored(course_id)[1]:
            found[("card", card["id"])] = (card_sha256(card), card)
        for q in self.recall_bank(course_id)[1]:
            found[("recall", q["id"])] = (recall_sha256(q), q)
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

    def triage(self, path=None):
        """Rapport de tri des liens écrit par ExamQualityTest : {(courseId, questionId): entrée} pour les liens dont
        l'empreinte est celle du contenu actuel. Story #102 : sans --triage, le rapport du dernier build
        (backend/target/) puis le rapport VERSIONNÉ (backend/src/test/resources/), disponible sans build."""
        paths = [Path(path)] if path else [self.root / p for p in TRIAGE_REPORTS]
        found = {}
        for report in paths:
            if not report.exists():
                continue
            try:
                links = json.loads(report.read_text(encoding="utf-8")).get("links", [])
            except (ValueError, AttributeError):
                continue
            for link in links:
                course_id, qid = link.get("courseId"), link.get("questionId")
                if (course_id, qid) in found or course_id not in self.course_ids():
                    continue
                current = self.items(course_id).get(("link", qid))
                if current is not None and current[0] == link.get("sha256"):
                    found[(course_id, qid)] = link
        return found

    def estimate(self, course_id, qid):
        """Story #102 : lien absent du rapport de tri (ou modifié depuis) : estimation par les termes communs."""
        question = self.items(course_id)[("link", qid)][1]
        ratio, closest = shared_terms_estimate(question, section_texts(self.courses / f"{course_id}.md"))
        return {"sharedTermsRatio": ratio, "closestSection": closest, "estimated": True}

    def stale_triage(self):
        """Liens actuels que le rapport de tri VERSIONNÉ ne couvre pas (absent ou empreinte périmée) ; [] sans
        rapport versionné."""
        if not (self.root / SHIPPED_TRIAGE).exists():
            return []
        covered = self.triage(self.root / SHIPPED_TRIAGE)
        return [f"{course_id}/{qid}" for course_id in self.course_ids() for kind, qid in self.items(course_id)
                if kind == "link" and (course_id, qid) not in covered]

    def practice_examples(self, course_id):
        """Story #105 : exemples de code du cours avec leur difficulté d'après le rapport versionné
        (PracticeDifficultyReportTest) : [(rang, langage, première ligne, entrée du rapport ou None)] ; None = exemple
        que le rapport ne couvre pas (contenu modifié depuis : relancer les tests du backend)."""
        report_path = self.root / DIFFICULTY_REPORT
        entries = []
        if report_path.exists():
            try:
                course = json.loads(report_path.read_text(encoding="utf-8")).get("courses", {}).get(course_id) or {}
                entries = list(course.get("examples", []))
            except (ValueError, AttributeError):
                entries = []
        found = []
        for rank, (language, code) in enumerate(code_examples(self.courses / f"{course_id}.md"), 1):
            sha = text_sha256("\n".join(code))
            entry = next((e for e in entries if e.get("codeSha256") == sha and e.get("language") == language), None)
            if entry is not None:
                entries.remove(entry)
            found.append((rank, language, code[0].strip() if code else "", entry))
        return found

    def uncovered_examples(self, course_id):
        """Rangs des exemples de code que le rapport des difficultés ne couvre pas (story #105)."""
        return [rank for rank, _, _, entry in self.practice_examples(course_id) if entry is None]

    def items_sheet(self, course_ids, triage=None, limit=None):
        """Fiche unique (story #99) des affirmations vrai/faux et des liens question -> section pas encore
        confirmés : une case par élément, avec son empreinte ; cochez ce que vous avez vérifié (partiel possible).
        Story #101 : les liens sont classés du plus DOUTEUX au plus sûr d'après le rapport de tri (analyse
        approchée : elle ordonne le travail, l'expert tranche) ; --limit = les N éléments prioritaires.
        Story #102 : un lien que le rapport ne couvre pas (ajouté ou modifié depuis) est classé d'après une
        estimation par les termes communs, au lieu de retomber dans l'ordre des fichiers."""
        triage = dict(triage or {})
        for course_id in course_ids:
            for qid in self.unconfirmed(course_id)["sectionLinks"]:
                if (course_id, qid) not in triage:
                    triage[(course_id, qid)] = self.estimate(course_id, qid)
        pending = []
        for course_rank, course_id in enumerate(course_ids):
            left = self.unconfirmed(course_id)
            for qid in left["sectionLinks"]:
                link = triage[(course_id, qid)]
                ratio = link["sharedTermsRatio"] if link.get("estimated") else link["meaningRatio"]
                pending.append(((0, ratio), course_rank, course_id, "link", qid))
            for qid in left["trueFalseStatements"]:
                pending.append(((1, 0), course_rank, course_id, "tf", qid))
            for qid in left["keyTakeaways"]:
                pending.append(((2, 0), course_rank, course_id, "kt", qid))
            for qid in left["authoredFlashcards"]:
                pending.append(((3, 0), course_rank, course_id, "card", qid))
            for qid in left["recallQuestions"]:
                pending.append(((4, 0), course_rank, course_id, "recall", qid))
        pending.sort(key=lambda p: (p[0], p[1]))
        selected = pending[:limit] if limit else pending
        lines = ["# Review sheet: items awaiting a human confirmation", "",
                 "True/false statements, question-to-section links, key takeaways, authored flashcards and",
                 "end-of-section recall questions.", "",
                 "Tick `- [x]` each item you have checked; leave the others unticked (they stay pending).",
                 "Each box carries the fingerprint of the item: if the item changes, its confirmation is no longer",
                 "valid and it comes back here. Record the ticked items with:", "",
                 "```bash",
                 "python3 scripts/course-review.py confirm --sheet review-sheets/items.md --reviewer \"<your name>\"",
                 "```", "",
                 "Links come first, the most doubtful first. The automatic checks only ORDER this work: they compare",
                 "word frequencies in a small corpus of course sections, they do not understand the text. Your",
                 "judgement decides: a link you confirm is accepted even if the automatic checks doubt it.", ""]
        for course_rank, course_id in enumerate(course_ids):
            mine = [p for p in selected if p[2] == course_id]
            if not mine:
                continue
            items = self.items(course_id)
            titles = section_titles(self.courses / f"{course_id}.md")
            lines += [f"## {course_id}", ""]
            for _, _, _, kind, qid in mine:
                sha, q = items[(kind, qid)]
                if kind == "recall":
                    order = q.get("section")
                    title = titles[order - 1] if order and 0 < order <= len(titles) else "MISSING SECTION"
                    lines += [f"### Recall question `{qid}` (section {order}. {title})", "", f"Question: {q['prompt']}", ""]
                    if q.get("type") == "TRUE_FALSE":
                        lines += [f"True or false. Correct answer: **{q['correctOptionId'].capitalize()}**", ""]
                    else:
                        for o in q.get("options") or []:
                            mark = "**correct**" if o["id"] == q["correctOptionId"] else "distractor"
                            lines.append(f"- {o['id']}) {o['label']} ({mark})")
                        lines.append("")
                    lines += [f"Explanation: {q['explanation']}", ""]
                elif kind == "kt":
                    lines += [f"### Key takeaway `{qid}` (section {q['section']}. {q['title']})", "",
                              f"Point: {q['point']}", ""]
                elif kind == "card":
                    lines += [f"### Authored flashcard `{qid}`", "", f"Front: {q['front']}", "", f"Back: {q['back']}", ""]
                    if q.get("explanation"):
                        lines += [f"Explanation: {q['explanation']}", ""]
                elif kind == "tf":
                    lines += [f"### True/false `{qid}`", "", f"Statement: {q['prompt']}", "",
                              f"Correct answer: **{q['correctOptionId'].capitalize()}**", "",
                              f"Explanation: {q['explanation']}", ""]
                else:
                    order = q["section"]
                    title = titles[order - 1] if 0 < order <= len(titles) else "MISSING SECTION"
                    lines += [f"### Link `{qid}`", "", f"Question: {q['prompt']}", "",
                              f"Linked course section: {order}. {title}", ""]
                    link = triage.get((course_id, qid))
                    if link:
                        closest = link.get("closestSection")
                        if link.get("estimated"):
                            hint = ("Automatic check (rough estimate, the triage report does not cover this link "
                                    f"yet): shared terms {link['sharedTermsRatio']:.2f} of the closest section")
                        else:
                            hint = (f"Automatic check (approximate): closeness in meaning {link['meaningRatio']:.2f} "
                                    f"of the closest section, shared terms {link.get('sharedTermsRatio', 0):.2f}")
                        if closest and closest != order:
                            other = titles[closest - 1] if 0 < closest <= len(titles) else "?"
                            hint += f"; closest section: {closest}. {other}"
                        lines += [hint + ".", ""]
                lines += [f"- [ ] {ITEM_CHECKS[kind]} {{{kind}:{course_id}:{qid}:{sha}}}", ""]
        header = f"{len(selected)} item(s) awaiting a human confirmation"
        if len(selected) < len(pending):
            header += f" in this sheet ({len(pending)} in total)"
        lines.insert(4, header + ".")
        lines.insert(5, "")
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

    def adopt(self, report, date):
        """Reporte dans les fichiers d'examen les modifications faites en base (export de /actuator/examedits) ;
        tout ou rien : une seule question dont le fichier a changé depuis sa version de base => refus."""
        edits = report.get("edits") if isinstance(report, dict) else None
        if not isinstance(edits, list):
            raise SystemExit("Not an /actuator/examedits export (no \"edits\" list).")
        exams, problems, adopted = {}, [], []
        for edit in edits:
            course_id, qid, edited = edit.get("courseId"), edit.get("questionId"), edit.get("edited")
            if course_id not in self.course_ids() or not (self.exams / f"{course_id}.json").exists():
                problems.append(f"{course_id}/{qid}: unknown course")
                continue
            if not isinstance(edited, dict) or edited.get("id") != qid:
                problems.append(f"{course_id}/{qid}: malformed edit")
                continue
            exam = exams.setdefault(course_id, self.exam(course_id))
            questions = exam["questions"]
            index = next((i for i, q in enumerate(questions) if q.get("id") == qid), None)
            current = normalized_question(questions[index]) if index is not None else None
            if current == normalized_question(edited):
                continue  # déjà reporté
            if edit.get("kind") == "database-only" and index is None:
                questions.append(edited)
            elif index is not None and edit.get("base") is not None \
                    and current == normalized_question(edit["base"]):
                questions[index] = edited
            else:
                problems.append(f"{course_id}/{qid}: the exam file no longer holds the version the database edit "
                                "started from (merge it by hand, then record the review)")
                continue
            adopted.append((course_id, qid, edit))
        if problems:
            raise SystemExit("Nothing adopted:\n" + "\n".join(problems))
        for course_id in sorted({c for c, _, _ in adopted}):
            path = self.exams / f"{course_id}.json"
            path.write_text(json.dumps(exams[course_id], indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        for course_id, qid, edit in adopted:
            entry = self.data["courses"].setdefault(course_id, {})
            entry.setdefault("databaseEdits", []).append({
                "questionId": qid,
                "fingerprint": edit.get("fingerprint"),
                "changedFields": edit.get("changedFields") or [],
                "adoptedAt": date,
            })
        return adopted

    def adopt_recall(self, report, date):
        """Story #121 : reporte dans les fichiers de rappel les banques modifiées en ligne (export
        /api/admin/recall/edits) ; tout ou rien : un fichier qui ne contient plus la version de base => refus."""
        edits = report.get("edits") if isinstance(report, dict) else None
        if not isinstance(edits, list) or report.get("format") != RECALL_EDITS_FORMAT:
            raise SystemExit("Not a recall-edits.json export of the Admin screen (format " + RECALL_EDITS_FORMAT + ").")
        problems, adopted = [], []
        for edit in edits:
            course_id = edit.get("courseId") if isinstance(edit, dict) else None
            edited = edit.get("edited") if isinstance(edit, dict) else None
            if course_id not in self.course_ids() or not (self.exams / f"{course_id}.json").exists():
                problems.append(f"{course_id}: unknown course (created online? it has no course file to report into)")
                continue
            if not isinstance(edited, list) or not all(isinstance(q, dict) and q.get("id") for q in edited):
                problems.append(f"{course_id}: malformed edit")
                continue
            if not edited:
                problems.append(f"{course_id}: the recall bank was emptied online (remove the file by hand if "
                                "intended: every section needs its recall questions)")
                continue
            path = self.recall / f"{course_id}.json"
            current = self.recall_bank(course_id)[1] if path.exists() else None
            wanted = recall_file_questions(edited)
            base = edit.get("base")
            if current is not None and normalized_bank(current) == normalized_bank(wanted):
                continue  # déjà reporté
            if (current is None and base is None) or (current is not None and isinstance(base, list)
                                                      and normalized_bank(current) == normalized_bank(base)):
                adopted.append((course_id, wanted, edit))
            else:
                problems.append(f"{course_id}: the recall file no longer holds the version the online edit started "
                                "from (merge it by hand, then record the review)")
        if problems:
            raise SystemExit("Nothing adopted:\n" + "\n".join(problems))
        self.recall.mkdir(parents=True, exist_ok=True)
        for course_id, wanted, edit in adopted:
            path = self.recall / f"{course_id}.json"
            path.write_text(json.dumps({"courseId": course_id, "questions": wanted}, indent=2, ensure_ascii=False)
                            + "\n", encoding="utf-8")
            entry = self.data["courses"].setdefault(course_id, {})
            entry.setdefault("recallDatabaseEdits", []).append({
                "fingerprint": edit.get("fingerprint"),
                "questions": [q["id"] for q in wanted],
                "adoptedAt": date,
            })
        return [course_id for course_id, _, _ in adopted]

    def verify_sheet(self, course_id, text):
        """Fiche remplie par l'expert : version actuelle, aucune case oubliée, toutes les cases de la fiche."""
        course, exam, _ = self.current(course_id)
        cards_sha = self.authored(course_id)[0]
        recall_sha = self.recall_bank(course_id)[0]
        if course not in text or exam not in text or (cards_sha is not None and cards_sha not in text) \
                or (recall_sha is not None and recall_sha not in text):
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
            uncovered = self.uncovered_examples(course_id)
            if uncovered:
                raise SystemExit(f"{course_id}: the practice difficulty of code example(s) {uncovered} is not in "
                                 f"{DIFFICULTY_REPORT}: run the backend tests (mvn -pl backend -am test), regenerate "
                                 "the sheet and check these difficulties.")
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
        database_edits = previous_entry.get("databaseEdits")
        recall_database_edits = previous_entry.get("recallDatabaseEdits")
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
        recall_sha, recall = self.recall_bank(course_id)
        if recall_sha is not None:
            self.data["courses"][course_id]["recallSha256"] = recall_sha
            self.data["courses"][course_id]["recallQuestionsReviewed"] = [q["id"] for q in recall]
        if kind == "human":
            self.data["courses"][course_id]["humanConfirmations"] = self.to_confirm(course_id)
        if item_confirmations:
            self.data["courses"][course_id]["itemConfirmations"] = item_confirmations
        if database_edits:
            self.data["courses"][course_id]["databaseEdits"] = database_edits
        if recall_database_edits:
            self.data["courses"][course_id]["recallDatabaseEdits"] = recall_database_edits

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
        recall_sha, recall = self.recall_bank(course_id)
        if recall_sha is not None:
            lines.append(f"- End-of-section recall bank: `backend/src/main/resources/recall/{course_id}.json` "
                         f"(SHA-256 `{recall_sha}`)")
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
        summary = lesson_summary(self.courses / f"{course_id}.md")
        lines += ["", "## Lesson summary", "",
                  f"{len(summary)} points summarise the whole lesson (shown at its end, before the exam, and in the "
                  f"module of the roadmap). Check each one: {SUMMARY_CHECK}.", ""]
        lines += [f"- [ ] {point}" for point in summary] or ["- (no lesson summary)"]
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
        examples = self.practice_examples(course_id)
        if examples:
            lines += ["## Code examples: practice difficulty", "",
                      f"{len(examples)} code examples. Their practice time depends on their difficulty (easy x0.5, "
                      "normal x1, hard x2). Unless the author declared it, the difficulty is INFERRED by an "
                      "approximate heuristic (structures and a hand-made list of difficult notions): confirm each "
                      f"inferred difficulty, {DIFFICULTY_CHECK}.", ""]
            for rank, language, first, entry in examples:
                where = f"Example {rank} (`{language}`, {('section ' + str(entry['section']) + ', ') if entry else ''}" \
                        f"first line: `{first}`)"
                if entry is None:
                    lines.append(f"- {where}: not in {DIFFICULTY_REPORT}; run the backend tests and regenerate "
                                 "this sheet")
                elif entry.get("declared"):
                    lines.append(f"- {where}: difficulty **{entry['difficulty']}** declared by the author")
                else:
                    reasons = ", ".join(DIFFICULTY_REASONS.get(r, r) for r in entry.get("reasons", [])) \
                        or "plain code, no structure nor difficult notion"
                    lines.append(f"- [ ] {where}: inferred difficulty **{entry['difficulty']}** ({reasons}) is "
                                 f"right; {DIFFICULTY_CHECK}")
            lines.append("")
        if recall:
            lines += ["## End-of-section recall questions", "",
                      f"{len(recall)} questions asked right after reading a section (never drawn in the exam). "
                      "Check each one.", ""]
            for q in recall:
                title = titles[q["section"] - 1] if 0 < q.get("section", 0) <= len(titles) else "MISSING SECTION"
                lines += [f"### Recall `{q['id']}` (section {q.get('section')}. {title}): {q['prompt']}", ""]
                if q.get("type") == "TRUE_FALSE":
                    lines.append(f"True or false. Correct answer: **{q['correctOptionId'].capitalize()}**")
                for o in q.get("options") or []:
                    mark = "**correct**" if o["id"] == q["correctOptionId"] else "distractor"
                    lines.append(f"- {o['id']}) {o['label']} ({mark})")
                lines += ["", f"Explanation: {q['explanation']}", ""]
                lines += [f"- [ ] {item}" for item in RECALL_CHECKS]
                lines.append("")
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
    chk.add_argument("--strict-triage", action="store_true",
                     help="échoue si le rapport de tri versionné est périmé (CI) ; sinon simple avertissement : "
                          "les tests du backend le régénèrent eux-mêmes en local")
    sht = sub.add_parser("sheet")
    sht.add_argument("course_ids", nargs="*")
    sht.add_argument("--out", default=None, help="dossier de sortie (défaut : <dépôt>/review-sheets)")
    sht.add_argument("--items", action="store_true", help="une seule fiche (items.md) des vrai/faux, liens, points clés et flashcards rédigées à confirmer un par un")
    sht.add_argument("--triage", default=None,
                     help="rapport de tri des liens (défaut : backend/target/section-link-triage.json puis le "
                          "rapport versionné backend/src/test/resources/section-link-triage.json) : liens les plus "
                          "douteux d'abord")
    sht.add_argument("--limit", type=int, default=None, help="--items : seulement les N éléments prioritaires")
    cnf = sub.add_parser("confirm")
    cnf.add_argument("--sheet", required=True)
    cnf.add_argument("--reviewer", required=True)
    cnf.add_argument("--date", default=datetime.date.today().isoformat())
    sht.add_argument("--pending", action="store_true", help="seulement les cours sans relecture humaine à jour (ou sans confirmation des vrai/faux, des liens, des points clés et des flashcards)")
    adp = sub.add_parser("adopt")
    adp.add_argument("--edits", required=True, help="copie du JSON de /actuator/examedits")
    adp.add_argument("--date", default=datetime.date.today().isoformat())
    adr = sub.add_parser("adopt-recall")
    adr.add_argument("--edits", required=True, help="recall-edits.json téléchargé sur l'écran Admin")
    adr.add_argument("--date", default=datetime.date.today().isoformat())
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
            (out / "items.md").write_text(register.items_sheet(ids, register.triage(args.triage), args.limit),
                                          encoding="utf-8")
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
    if args.command == "adopt":
        adopted = register.adopt(json.loads(Path(args.edits).read_text(encoding="utf-8")), args.date)
        register.save()
        for course_id, qid, _ in adopted:
            print(f"{course_id}/{qid}: database edit reported in the exam file.")
        courses = sorted({c for c, _, _ in adopted})
        if courses:
            print("Review these courses again, then: python3 scripts/course-review.py record "
                  + " ".join(courses) + " --kind ... --reviewer ... --notes ...")
        else:
            print("Nothing to adopt.")
        return 0
    if args.command == "adopt-recall":
        adopted = register.adopt_recall(json.loads(Path(args.edits).read_text(encoding="utf-8")), args.date)
        register.save()
        for course_id in adopted:
            print(f"{course_id}: online recall edits reported in recall/{course_id}.json.")
        if adopted:
            print("Run the backend tests (recall rules), review these courses again, then: python3 "
                  "scripts/course-review.py record " + " ".join(adopted) + " --kind ... --reviewer ... --notes ...")
        else:
            print("Nothing to adopt.")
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
            problems.append(f"{course_id}: true/false statements, question-to-section links, key takeaways, "
                            "authored flashcards or recall questions not confirmed by the human review (record it again with --sheet)")
    if args.command == "check":
        stale = register.stale_triage()
        if stale:
            # Story #103 : les tests du backend (ExamQualityTest) le régénèrent d'eux-mêmes hors CI ; un lien non
            # couvert est de toute façon estimé par « sheet --items ». Échec seulement avec --strict-triage (CI).
            message = (f"{SHIPPED_TRIAGE} does not cover {len(stale)} current link(s) ({', '.join(stale[:5])}"
                       + (", ..." if len(stale) > 5 else "") + "): run the backend tests (mvn -pl backend -am test) "
                       "to regenerate it, then commit it")
            if args.strict_triage:
                problems.append(message)
            else:
                print(f"Warning: {message}", file=sys.stderr)
        # Story #105 : rapport des difficultés des exemples de code (PracticeDifficultyReportTest), même règle.
        uncovered = [f"{c}#{rank}" for c in register.course_ids() for rank in register.uncovered_examples(c)]
        if uncovered:
            message = (f"{DIFFICULTY_REPORT} does not cover {len(uncovered)} code example(s) ({', '.join(uncovered[:5])}"
                       + (", ..." if len(uncovered) > 5 else "") + "): run the backend tests (mvn -pl backend -am "
                       "test) to regenerate it, then commit it")
            if args.strict_triage:
                problems.append(message)
            else:
                print(f"Warning: {message}", file=sys.stderr)
    total = len(register.course_ids())
    print(f"{human}/{total} course(s) reviewed by a human in their current version.")
    print(f"Awaiting a human confirmation: {pending['trueFalseStatements']} true/false statement(s), "
          f"{pending['sectionLinks']} question-to-section link(s), {pending['keyTakeaways']} key takeaway(s), "
          f"{pending['authoredFlashcards']} authored flashcard(s), {pending['recallQuestions']} recall question(s).")
    if args.command == "check":
        for problem in problems:
            print(problem, file=sys.stderr)
        return 1 if problems else 0
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
