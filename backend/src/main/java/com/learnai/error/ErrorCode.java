package com.learnai.error;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Codes STABLES des messages d'erreur de l'API (story #117) : chaque réponse d'erreur porte {@code code} (nom de la
 * constante) ; le front affiche la traduction {@code errors.<CODE>} de la langue active (repli générique si le code
 * lui est inconnu) ; {@code message} (anglais, ci-dessous) reste présent en secours. Paramètres nommés {@code {nom}}
 * (mêmes noms dans les traductions du front, vérifiés par {@code check-locales}).
 * <p>
 * Codes « globaux » (champ {@code code}) et codes de CHAMP ({@code fieldCodes}) partagent cette énumération.
 * Tout code ajouté exige sa traduction dans {@code frontend/src/locales/{fr,en}.json} : la liste est exportée dans
 * {@code frontend/src/locales/error-codes.json} par {@code ErrorCodeExportTest} puis contrôlée par
 * {@code npm run check:locales} (CI). Ne jamais renommer un code : le changer = le retirer et en créer un autre.
 */
public enum ErrorCode {

    // --- Génériques
    VALIDATION_FAILED("Invalid request data."),
    MALFORMED_REQUEST("Malformed request body."),
    AUTHENTICATION_REQUIRED("Authentication required."),
    ACCESS_DENIED("Access denied."),
    CSRF_TOKEN_INVALID("Invalid or missing CSRF token."),
    SERVICE_STARTING("The service is starting, please retry in a few seconds."),
    CONCURRENT_UPDATE("Concurrent update, please retry."),
    UNKNOWN_QUESTION("Unknown question."),
    // Champs : validation des requêtes (annotations Jakarta)
    FIELD_REQUIRED("This field is required."),
    FIELD_INVALID_EMAIL("Please enter a valid email address."),
    FIELD_INVALID("Invalid value."),
    FIELD_PASSWORD_POLICY("Password must contain at least 12 characters, including a letter and a digit."),

    // --- Comptes et sessions
    AUTH_INVALID_REGISTRATION("Invalid registration data."),
    AUTH_INVALID_PASSWORD("Invalid password."),
    AUTH_PASSWORD_TOO_LONG("Password is too long."),
    AUTH_PASSWORD_UNCHANGED("The new password must be different from the current one."),
    AUTH_INVALID_CREDENTIALS("Invalid email or password."),
    AUTH_ACCOUNT_LOCKED("Too many failed login attempts. Your account is locked, try again in {minutes} minutes."),
    AUTH_NETWORK_LOCKED("Too many failed login attempts from your network, try again in {minutes} minutes."),
    AUTH_ACCOUNT_LOCKED_DISTRIBUTED("Too many failed login attempts on this account, try again in {minutes} minutes."
            + " You can still log in from a device you have already used."),
    AUTH_REGISTRATION_RATE_LIMITED("Too many sign-up or email requests from your network. Please try again in "
            + "{minutes} minutes."),
    AUTH_SIGNUPS_PAUSED("New sign-ups are temporarily paused. Please try again later."),
    AUTH_EMAIL_NOT_VERIFIED("Please confirm your email address before signing in. Check your inbox for the "
            + "verification link."),
    AUTH_EMAIL_NOT_VERIFIED_FIELD("Email address not verified."),
    AUTH_PASSWORD_CHANGE_REQUIRED("Your password no longer meets our security rules. Please choose a new one to "
            + "continue."),
    AUTH_PASSWORD_CHANGE_REQUIRED_FIELD("Password change required."),
    AUTH_VERIFICATION_TOKEN_INVALID("This verification link is invalid or has expired."),
    AUTH_RESET_TOKEN_INVALID("This password reset link is invalid or has expired."),
    AUTH_REGISTRATION_PROOF_INVALID("The sign-up check failed or expired. Please try again."),
    AUTH_PUBLIC_ADDRESS_INVALID("Invalid public address."),
    AUTH_PUBLIC_ADDRESS_FORMAT("Enter an absolute http(s):// address without query string."),
    TIME_ZONE_INVALID("Invalid time zone."),
    TIME_ZONE_FORMAT("Use an IANA time zone such as Europe/London."),
    ADMIN_NO_ACCOUNT("No account with this email."),
    ADMIN_NOT_ADMIN("This account is not an administrator."),
    ADMIN_OWNER("This administrator is set by ADMIN_EMAILS and cannot be removed here."),
    ADMIN_SELF("You cannot remove your own administrator role."),

    // --- Parcours, cours
    ROADMAP_NOT_FOUND("Roadmap not found."),
    COURSE_NOT_FOUND("Course not found."),
    COURSE_LOCKED("This course is locked. Validate its prerequisite modules first."),
    COURSE_NOT_READ("Read every section of the course before taking the exam."),
    SECTION_NOT_FOUND("Section not found."),

    // --- Examens
    EXAM_NOT_FOUND("Exam not found."),
    EXAM_CORRECTION_NOT_FOUND("No exam correction to show."),
    EXAM_STALE("This exam is no longer current, please reload it."),
    EXAM_ATTEMPT_LOCKED("Please wait before retaking this exam: review the course in the meantime."),
    EXAM_INVALID_ANSWERS("Invalid exam answers."),
    EXAM_CHOOSE_OPTION("Please choose one of the options."),
    EXAM_SHORT_ANSWER_REQUIRED("Please type a short answer."),
    EXAM_SHORT_ANSWER_TOO_LONG("Your answer is too long ({max} characters at most)."),
    EXAM_QUESTION_NOT_FOUND("Exam question not found."),
    /** Story #61 : exercice de code d'un examen. */
    CODE_EXERCISE_NOT_FOUND("This exam has no code exercise."),
    CODE_EXERCISE_INVALID("Invalid code submission."),
    CODE_EXERCISE_CODE_REQUIRED("Write some code before running the tests."),
    CODE_EXERCISE_CODE_TOO_LONG("Your code is too long ({max} characters at most)."),
    CODE_EXERCISE_RUN_IN_PROGRESS("Your previous run is not finished yet."),
    /** Story #249 : tests cachés d'un exercice (administration). */
    EXERCISE_HIDDEN_TESTS_INVALID("Invalid hidden tests."),
    EXERCISE_HIDDEN_TESTS_TOO_MANY("An exercise has at most {max} hidden tests."),
    EXERCISE_HIDDEN_TESTS_STALE("The hidden tests have changed since they were loaded, please reload them."),
    EXERCISE_HIDDEN_TEST_NAME_REQUIRED("Enter the technical name of the test."),
    EXERCISE_HIDDEN_TEST_NAME_INVALID("Use lower-case letters, digits and underscores, starting with a letter "
            + "({max} characters at most)."),
    EXERCISE_HIDDEN_TEST_NAME_DUPLICATE("Another hidden test already has this name."),
    EXERCISE_HIDDEN_TEST_LABEL_REQUIRED("Enter the English label of the test."),
    EXERCISE_HIDDEN_TEST_LABEL_TOO_LONG("Enter at most {max} characters."),
    EXERCISE_HIDDEN_TEST_CODE_REQUIRED("Enter the Python code of the test."),
    EXERCISE_HIDDEN_TEST_CODE_TOO_LONG("The code is too long ({max} characters at most)."),
    EXERCISE_HIDDEN_TEST_CODE_NOT_A_TEST("The code must define a function test_... that uses assert."),
    EXERCISE_HIDDEN_TEST_CODE_DUPLICATE("Another hidden test already has exactly this code."),
    CODE_SANDBOX_UNAVAILABLE("Code cannot be run right now. Please try again later."),
    CODE_SANDBOX_BUSY("Many learners are running code right now. Please try again in a few seconds."),
    /** Story #250 : bouton « Run » d'un exercice (service d'exécution Python, runner-service). */
    CODE_RUN_CODE_TOO_LARGE("Your code is too large ({max} KB at most)."),
    CODE_RUN_RATE_LIMITED("You have run your code many times in a row. Please wait {seconds} s before running it again."),
    CODE_RUN_SYNTAX_ERROR("Your code has a syntax error."),
    CODE_RUN_RUNTIME_ERROR("Your code raised an error while running."),
    CODE_RUN_TIMEOUT("Your program was stopped after {seconds} s: look for an endless loop or a very long computation."),
    CODE_RUN_MEMORY_LIMIT("Your program used more memory than allowed and was stopped."),
    CODE_RUN_OUTPUT_TRUNCATED("Your program printed too much: the output has been truncated."),
    CODE_RUNNER_BUSY("The code runner is busy. Please try again in a few seconds."),
    CODE_RUNNER_UNAVAILABLE("The code runner service is unavailable right now. You can keep writing your code and "
            + "run it later."),
    /** Story #251 : bouton « Validate » (tests cachés) d'un exercice sans test caché. */
    CODE_VALIDATION_NOT_AVAILABLE("This exercise has no hidden tests to validate your code."),
    EXAM_MERGE_CONFLICT_NOT_FOUND("Merge conflict not found."),
    EXAM_REVIEW_ITEM_NOT_FOUND("Review item not found."),
    EXAM_INVALID_QUESTION("Invalid exam question."),
    EXAM_FINGERPRINT_REQUIRED("The fingerprint of the item is required."),
    EXAM_UNKNOWN_QUESTION_TYPE("Unknown question type."),
    EXAM_ONLY_CONFLICT_FIELDS("Only fields in conflict can be restored."),
    EXAM_QUESTION_REQUIRED("The question is required."),
    EXAM_QUESTION_ID_FIXED("The question id cannot be changed here."),
    EXAM_QUESTIONS_REQUIRED("The questions are required."),
    EXAM_EMPTY_QUESTION("Empty question."),
    /** Texte d'un validateur de contenu (anglais), repris tel quel dans {@code detail}. */
    EXAM_QUESTION_REJECTED("{detail}"),
    EXAM_STALE_QUESTION("This question changed meanwhile, please reload it."),
    EXAM_STALE_REVIEW_ITEM("This review item changed meanwhile, please reload it."),
    EXAM_STALE_RECALL("These recall questions changed meanwhile, please reload them."),
    EXAM_STALE_BANK("This exam changed meanwhile, please reload it."),
    EXAM_STALE_CONFLICT("This merge conflict is no longer current, please reload it."),

    // --- Positionnement
    PLACEMENT_NOT_FOUND("No placement result yet."),
    PLACEMENT_QUESTIONNAIRE_NOT_FOUND("No placement questionnaire for this roadmap."),
    PLACEMENT_INVALID_ANSWERS("Invalid placement answers."),
    PLACEMENT_ANSWER_REQUIRED("Please answer this question."),
    PLACEMENT_UNKNOWN_OPTION("Unknown answer option."),

    // --- Flashcards
    FLASHCARD_NOT_FOUND("Flashcard not found."),
    FLASHCARD_NOT_IN_DECK("Validate this course to add its flashcards to your deck."),
    FLASHCARD_NOT_DUE("This flashcard is not due yet."),
    /** Story #126 : séance de révision inconnue, déjà enregistrée ou trop ancienne. */
    REVIEW_SESSION_NOT_FOUND("No review session to record."),
    FLASHCARD_INVALID_RATING("Invalid rating."),
    FLASHCARD_RATING_CHOICES("Choose AGAIN, HARD, GOOD or EASY."),
    /** Story #146 : lien de désinscription des rappels de révision inconnu ou altéré. */
    REVIEW_REMINDER_UNSUBSCRIBE_INVALID("This unsubscribe link is invalid. Turn reminders off from your profile."),

    // --- Glossaire et quiz de révision mixte (story #140)
    GLOSSARY_TERM_NOT_FOUND("Glossary term not found."),
    // Story #145 : glossaire saisi en ligne (administration)
    GLOSSARY_INVALID_TERM("Invalid glossary term."),
    GLOSSARY_TERM_EXISTS("This term is already in the glossary."),
    GLOSSARY_TERM_RENAMED("The first English form identifies the term and cannot change."),
    GLOSSARY_FORM_USED("One of these English forms already belongs to another term."),
    GLOSSARY_FORMS_DUPLICATE("Enter each form only once."),
    GLOSSARY_FORMS_TOO_LONG("Enter at most {count} forms of at most {max} characters."),
    GLOSSARY_DEFINITION_TOO_LONG("Enter at most {max} characters."),
    GLOSSARY_SHIPPED_TERM("A shipped glossary term cannot be removed online; edit it instead."),
    GLOSSARY_DEFINITION_NOT_ENGLISH("Write the definition in correct British English: {detail}"),
    GLOSSARY_DEFINITION_NOT_PLAIN("Write the definition in simple English (level B1): {detail}"),
    GLOSSARY_REVIEW_SHIPPED_TERM("A shipped glossary term is reviewed in the translation register, not online."),
    GLOSSARY_REVIEW_STALE("This term has changed since it was loaded, please reload it."),
    GLOSSARY_REVIEW_INCOMPLETE("Check every point of the review."),
    REVIEW_QUIZ_EMPTY("Validate at least {min} courses to practise with the mixed review quiz."),
    REVIEW_QUIZ_QUESTION_NOT_FOUND("This quiz question is not part of your reviews."),
    REVIEW_QUIZ_INVALID_ANSWER("Invalid quiz answer."),
    WEEKLY_QUIZ_LOCKED("Validate at least {min} modules to unlock the weekly review quiz."),
    WEEKLY_QUIZ_STALE("This week's quiz has changed, please reload it."),

    // --- Rappel de fin de section
    RECALL_QUESTION_NOT_FOUND("No recall question for this section."),
    RECALL_STALE("This recall question is no longer current, please reload it."),
    RECALL_INVALID_ANSWER("Invalid recall answer."),
    RECALL_ANSWER_REQUIRED("Please give an answer."),
    RECALL_SKIP_LIST_REQUIRED("List the questions you skip."),
    RECALL_INVALID_QUESTIONS("Invalid recall questions."),
    RECALL_NO_FILE("There is no delivered recall file for this course."),
    RECALL_SECTION_MISSING("question {questionId}: section {section} does not exist in the course"),

    // --- Administration du contenu
    CONTENT_INVALID_COURSE("Invalid course."),
    CONTENT_INVALID_STEP("Invalid step."),
    CONTENT_INVALID_FLASHCARD("Invalid flashcard."),
    CONTENT_INVALID_REVIEW("Invalid review."),
    CONTENT_STEP_NOT_FOUND("Step not found."),
    CONTENT_FLASHCARD_NOT_FOUND("Flashcard not found."),
    CONTENT_NO_EXAM("A course cannot be published without an exam."),
    /**
     * Story #57 : banque d'au moins {@code ExamDefinition.MIN_BANK_SIZE} questions. Story #127 : nombre jamais écrit
     * ici, paramètre {@code min} (= {@code ExamDefinition.MIN_BANK_SIZE}, posé par {@code ContentAdminService}).
     */
    CONTENT_EXAM_TOO_SMALL("A course cannot be published until its exam bank has at least {min} questions."),
    CONTENT_NO_CONTENT("A course cannot be published without content."),
    CONTENT_PUBLISHED_KEEPS_EXAM("A published course must keep its exam: unpublish it first."),
    CONTENT_DELETE_PUBLISHED("Unpublish the course before deleting it."),
    CONTENT_DELETE_FROM_FILES("This course comes from the seed files: unpublish it instead."),
    CONTENT_STEP_FROM_FILES("This step comes from the seed files and cannot be deleted."),
    CONTENT_STEP_HAS_COURSES("Move or delete the courses of this step first."),
    CONTENT_STEP_REQUIRED("Other steps require this step: change their prerequisites first."),
    /** Story #153 : publication d'un module sans aucun cours publié. */
    CONTENT_STEP_NOT_PUBLISHABLE("Publish at least one course of this module first."),
    CONTENT_REVERT_CREATED_ONLINE("This was created online: there is no delivered file to go back to."),
    CONTENT_REVERT_NOT_IN_FILES("This is no longer in the delivered files."),
    CONTENT_REVIEW_FROM_FILES("This course uses its delivered file: its review is recorded with "
            + "scripts/course-review.py."),
    CONTENT_REVIEW_STALE("The course changed since it was displayed: reload it and review it again."),
    /** Story #128 : variante française divergente de l'anglais (identifiants fautifs dans {@code detail}). */
    CONTENT_TRANSLATION_INCONSISTENT("The French translation does not match the English content: {detail}"),
    CONTENT_NOT_ENGLISH("A course cannot be published until its texts pass the English check."),
    CONTENT_NOT_REVIEWED("A human review of the current version is required before publishing "
            + "(CONTENT_REQUIRE_HUMAN_REVIEW)."),
    CONTENT_PUBLISHED_NEEDS_REVIEW("Unpublish the course before changing it: every change of a published course "
            + "must be reviewed again (CONTENT_REQUIRE_HUMAN_REVIEW)."),
    CONTENT_ENGLISH_REQUIRED("A published course only accepts correct English: {detail}"),
    CONTENT_REVIEW_INCOMPLETE("Check every point before recording the review: {points}."),
    CONTENT_ID_REQUIRED("The id is required."),
    CONTENT_ID_FORMAT("Use 2 to 63 lowercase letters, digits and hyphens."),
    CONTENT_ID_USED("This id is already used."),
    CONTENT_MARKDOWN_REQUIRED("The course content is required."),
    CONTENT_TITLE_REQUIRED("The title is required."),
    CONTENT_TITLE_LENGTH("Enter a title of 1 to {max} characters."),
    CONTENT_TEXT_TOO_LONG("At most {max} characters."),
    CONTENT_STEP_SAME_ROADMAP("Choose a step of the same roadmap."),
    CONTENT_STEP_UNKNOWN("Choose an existing step."),
    CONTENT_ROADMAP_UNKNOWN("Unknown roadmap."),
    CONTENT_PREREQUISITE_ONCE("Each prerequisite only once."),
    /** Texte d'un validateur de contenu (Markdown, graphe de prérequis…), repris tel quel dans {@code detail}. */
    CONTENT_REJECTED("{detail}"),
    CONTENT_COURSE_REQUIRED("The course is required."),
    CONTENT_CARD_ID_FORMAT("Use lowercase letters, digits and hyphens."),
    CONTENT_CARD_ID_USED("This id is already used in this course."),
    CONTENT_FRONT_REQUIRED("The front is required."),
    CONTENT_FRONT_LENGTH("Enter a front of 1 to {max} characters."),
    CONTENT_BACK_LENGTH("Enter a back of 1 to {max} characters."),
    CONTENT_FRONT_DUPLICATE("Another card of this course has the same front.");

    private static final Pattern PARAM = Pattern.compile("\\{([a-zA-Z]+)}");

    private final String message;

    ErrorCode(String message) {
        this.message = message;
    }

    /** Modèle anglais (paramètres {@code {nom}} non remplacés). */
    public String message() {
        return message;
    }

    /** Noms des paramètres du modèle, dans l'ordre. */
    public Set<String> parameters() {
        Set<String> names = new LinkedHashSet<>();
        Matcher m = PARAM.matcher(message);
        while (m.find()) {
            names.add(m.group(1));
        }
        return names;
    }

    /** Message anglais, paramètres remplacés (paramètre absent = laissé tel quel). Pur. */
    public String format(Map<String, ?> params) {
        if (params == null || params.isEmpty()) {
            return message;
        }
        Matcher m = PARAM.matcher(message);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Object value = params.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? m.group() : String.valueOf(value)));
        }
        m.appendTail(out);
        return out.toString();
    }
}
