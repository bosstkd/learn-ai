package com.learnai.exam;

import com.learnai.error.ErrorCode;
import com.learnai.course.CourseReadingService;
import com.learnai.course.CourseReviews;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Relecture EXPERTE en ligne (story #103) : les affirmations vrai/faux, les liens question -> section et (story #111)
 * les questions de RAPPEL de fin de section que le
 * registre de relecture ne confirme pas encore sont présentés à un expert (compte administrateur) sur l'écran
 * « Admin », un par un, avec le texte à vérifier ; il les confirme d'un clic ({@link #confirm}), sans dépôt Git ni
 * ligne de commande. Les confirmations sont gardées en base ({@link ExpertItemConfirmation}) avec leur empreinte,
 * puis exportées en fiche cochée ({@link #sheet}) que {@code course-review.py confirm --sheet} reporte dans le
 * registre (seule source des tests et de la diffusion). Le jugement reste humain : le code ne confirme rien.
 * Source : les fichiers d'examen RELUS ({@link ExamCatalog}, ce que le registre couvre) et les titres de section du
 * cours ({@link CourseReadingService#sectionTitles}) ; story #121 : pour le RAPPEL, la banque SERVIE en base
 * ({@link RecallBank}), questions créées ou modifiées en ligne comprises ({@link Item#online} : version absente des
 * fichiers livrés, à reporter avec {@code course-review.py adopt-recall} avant {@code confirm --sheet}).
 */
@Service
public class ExpertReviewService {

    public static final String TRUE_FALSE = "tf";
    public static final String LINK = "link";
    /** Story #111 : question de rappel de fin de section. */
    public static final String RECALL = "recall";
    /** Nom de la fiche téléchargée (commande {@code confirm --sheet}). */
    public static final String SHEET_FILE = "expert-confirmations.md";

    private final ExamCatalog catalog;
    private final RecallFiles recallFiles;
    private final RecallBank recallBank;
    private final CourseReadingService reading;
    private final CourseReviews reviews;
    private final ExpertItemConfirmationRepository confirmations;
    private final Clock clock;

    public ExpertReviewService(ExamCatalog catalog, RecallFiles recallFiles, RecallBank recallBank,
                               CourseReadingService reading, CourseReviews reviews,
                               ExpertItemConfirmationRepository confirmations, Clock clock) {
        this.catalog = catalog;
        this.recallFiles = recallFiles;
        this.recallBank = recallBank;
        this.reading = reading;
        this.reviews = reviews;
        this.confirmations = confirmations;
        this.clock = clock;
    }

    /** Confirmation donnée en ligne (null = pas encore). */
    public record ConfirmationView(String reviewer, Instant confirmedAt) {
    }

    /**
     * Élément à confirmer : vrai/faux ({@code answer} = {@code true|false}, {@code explanation}), lien
     * ({@code section}, {@code sectionTitle}) ou, story #111, question de rappel ({@code answer} = libellé de la
     * bonne réponse ou {@code true|false}, {@code options} = {@code id) label} des choix, section, explication).
     * Story #121 : {@code online} = question de rappel créée ou modifiée en ligne (sa version n'est pas celle du
     * fichier livré) : sa confirmation ne se reporte dans le registre qu'après {@code course-review.py adopt-recall}.
     */
    public record Item(String kind, String courseId, String questionId, String sha256, String prompt, String answer,
                       String explanation, Integer section, String sectionTitle, ConfirmationView confirmation,
                       List<String> options, boolean online) {

        public Item(String kind, String courseId, String questionId, String sha256, String prompt, String answer,
                    String explanation, Integer section, String sectionTitle, ConfirmationView confirmation,
                    List<String> options) {
            this(kind, courseId, questionId, sha256, prompt, answer, explanation, section, sectionTitle,
                    confirmation, options, false);
        }
    }

    /**
     * {@code pending} = éléments non confirmés par le registre ; {@code confirmedOnline} = dont confirmés ici ;
     * story #121 : {@code onlineRecall} = dont questions de rappel créées ou modifiées en ligne.
     */
    public record Items(int pending, int confirmedOnline, List<Item> items, int onlineRecall) {

        public Items(int pending, int confirmedOnline, List<Item> items) {
            this(pending, confirmedOnline, items, (int) items.stream().filter(Item::online).count());
        }
    }

    /** Éléments que le registre ne confirme pas encore (cours dans l'ordre alphabétique, liens d'abord). */
    public Items items(String courseId) {
        Map<String, ExpertItemConfirmation> given = new HashMap<>();
        confirmations.findAll().forEach(c -> given.put(c.id(), c));
        List<Item> items = new ArrayList<>();
        catalog.all().values().stream().sorted(Comparator.comparing(ExamDefinition::courseId))
                .filter(exam -> courseId == null || courseId.isBlank() || exam.courseId().equals(courseId))
                .forEach(exam -> {
                    items.addAll(pendingOf(exam, given));
                    items.addAll(pendingRecallOf(exam.courseId(), given));
                });
        int online = (int) items.stream().filter(i -> i.confirmation() != null).count();
        return new Items(items.size(), online, items);
    }

    private List<Item> pendingOf(ExamDefinition exam, Map<String, ExpertItemConfirmation> given) {
        String courseId = exam.courseId();
        Map<Integer, String> titles = reading.sectionTitles(courseId);
        List<Item> links = new ArrayList<>();
        List<Item> trueFalse = new ArrayList<>();
        for (ExamDefinition.Question q : exam.questions()) {
            if (q.section() != null) {
                String title = titles.getOrDefault(q.section(), "");
                if (!reviews.sectionLinkConfirmed(courseId, q.id(), q.prompt(), q.section(), title)) {
                    String sha = CourseReviews.itemSha256(LINK, q.prompt(), String.valueOf(q.section()), title);
                    links.add(new Item(LINK, courseId, q.id(), sha, q.prompt(), null, null, q.section(), title,
                            confirmationOf(given.get(ExpertItemConfirmation.idOf(LINK, courseId, q.id())), sha),
                            null));
                }
            }
            if (q.isTrueFalse() && !reviews.trueFalseConfirmed(courseId, q.id(), q.prompt(), q.correctOptionId(),
                    q.explanation())) {
                String sha = CourseReviews.itemSha256(TRUE_FALSE, q.prompt(), q.correctOptionId(), q.explanation());
                trueFalse.add(new Item(TRUE_FALSE, courseId, q.id(), sha, q.prompt(), q.correctOptionId(),
                        q.explanation(), null, null,
                        confirmationOf(given.get(ExpertItemConfirmation.idOf(TRUE_FALSE, courseId, q.id())), sha),
                        null));
            }
        }
        links.addAll(trueFalse);
        return links;
    }

    /**
     * Story #111 : questions de RAPPEL pas encore confirmées une par une ; story #121 : celles SERVIES (banque en
     * base, {@link RecallBank}), y compris créées ou modifiées en ligne ({@link Item#online}).
     */
    private List<Item> pendingRecallOf(String courseId, Map<String, ExpertItemConfirmation> given) {
        List<Item> recall = new ArrayList<>();
        Map<Integer, String> titles = null;
        Map<String, String> shipped = new HashMap<>();
        recallFiles.find(courseId).forEach(q -> shipped.put(q.id(), recallSha256(q)));
        for (ExamDefinition.Question q : recallBank.find(courseId)) {
            String sha = recallSha256(q);
            if (reviews.recallQuestionConfirmed(courseId, q.id(), sha)) {
                continue;
            }
            if (titles == null) {
                titles = reading.sectionTitles(courseId);
            }
            String answer = q.isTrueFalse() ? q.correctOptionId() : q.options().stream()
                    .filter(o -> o.id().equals(q.correctOptionId())).map(ExamDefinition.Option::label)
                    .findFirst().orElse(q.correctOptionId());
            recall.add(new Item(RECALL, courseId, q.id(), sha, q.prompt(), answer, q.explanation(), q.section(),
                    titles.getOrDefault(q.section(), ""),
                    confirmationOf(given.get(ExpertItemConfirmation.idOf(RECALL, courseId, q.id())), sha),
                    q.isTrueFalse() ? null : optionLines(q), isOnline(sha, shipped.get(q.id()))));
        }
        return recall;
    }

    /** Version servie différente de la version livrée (ou absente des fichiers) ? (pur) */
    static boolean isOnline(String servedSha, String shippedSha) {
        return !servedSha.equals(shippedSha);
    }

    private static List<String> optionLines(ExamDefinition.Question q) {
        return q.options().stream().map(o -> o.id() + ") " + o.label()).toList();
    }

    /** Empreinte d'une question de rappel ({@link CourseReviews#recallSha256}, même calcul que le script). */
    static String recallSha256(ExamDefinition.Question q) {
        return CourseReviews.recallSha256(q.section(), q.type().name(), q.prompt(),
                q.isTrueFalse() ? List.of() : optionLines(q), q.correctOptionId(), q.explanation());
    }

    /** Confirmation valable pour le contenu actuel (empreinte identique), sinon null (pur). */
    static ConfirmationView confirmationOf(ExpertItemConfirmation given, String currentSha) {
        return given != null && given.sha256().equals(currentSha)
                ? new ConfirmationView(given.reviewer(), given.confirmedAt()) : null;
    }

    /**
     * Confirme ({@code confirmed}) ou retire la confirmation d'un élément affiché avec l'empreinte {@code sha256}.
     *
     * @throws ExpertItemNotFoundException élément inconnu ou déjà confirmé par le registre (404)
     * @throws StaleExamEditException élément modifié depuis son affichage (409)
     */
    public Item confirm(String kind, String courseId, String questionId, String sha256, boolean confirmed,
                        String reviewer) {
        Item item = items(courseId).items().stream()
                .filter(i -> i.kind().equals(kind) && i.questionId().equals(questionId))
                .findFirst().orElseThrow(ExpertItemNotFoundException::new);
        if (!item.sha256().equals(sha256)) {
            throw new StaleExamEditException(ErrorCode.EXAM_STALE_REVIEW_ITEM);
        }
        String id = ExpertItemConfirmation.idOf(kind, courseId, questionId);
        if (!confirmed) {
            confirmations.deleteById(id);
            return withConfirmation(item, null);
        }
        ExpertItemConfirmation saved = confirmations.save(new ExpertItemConfirmation(id, kind, courseId, questionId,
                sha256, reviewer, clock.instant()));
        return withConfirmation(item, new ConfirmationView(saved.reviewer(), saved.confirmedAt()));
    }

    private static Item withConfirmation(Item i, ConfirmationView confirmation) {
        return new Item(i.kind(), i.courseId(), i.questionId(), i.sha256(), i.prompt(), i.answer(), i.explanation(),
                i.section(), i.sectionTitle(), confirmation, i.options(), i.online());
    }

    /**
     * Fiche cochée (format de {@code course-review.py sheet --items}) des éléments confirmés en ligne par
     * {@code reviewer} (tous les experts si null), à reporter dans le registre avec {@code confirm --sheet}.
     */
    public String sheet(String reviewer) {
        List<Item> confirmed = items(null).items().stream()
                .filter(i -> i.confirmation() != null)
                .filter(i -> reviewer == null || reviewer.equals(i.confirmation().reviewer()))
                .toList();
        return sheetOf(confirmed, Optional.ofNullable(reviewer).orElse("<your name>"));
    }

    /** Texte de la fiche (pur) : une case COCHÉE par élément, jeton {@code {kind:course:question:sha256}}. */
    static String sheetOf(List<Item> confirmed, String reviewer) {
        StringBuilder out = new StringBuilder();
        out.append("# Review sheet: items confirmed online\n\n")
                .append(confirmed.size()).append(" item(s) confirmed on the Admin screen.\n\n")
                .append("Record them in the course review register (from the repository root):\n\n")
                .append("```bash\n")
                .append("python3 scripts/course-review.py confirm --sheet ").append(SHEET_FILE).append(" --reviewer \"")
                .append(reviewer).append("\"\n")
                .append("```\n");
        long online = confirmed.stream().filter(Item::online).count();
        if (online > 0) {
            // Story #121 : version en ligne absente des fichiers : la reporter d'abord, sinon « confirm » la refuse.
            out.append("\n").append(online).append(" recall question(s) were created or edited online: first ")
                    .append("download the online recall edits (").append(RecallEdits.FILE_NAME)
                    .append(") and report them into the recall files:\n\n```bash\n")
                    .append("python3 scripts/course-review.py adopt-recall --edits ").append(RecallEdits.FILE_NAME)
                    .append("\n```\n");
        }
        String course = null;
        for (Item i : confirmed) {
            if (!i.courseId().equals(course)) {
                course = i.courseId();
                out.append("\n## ").append(course).append("\n");
            }
            String what = TRUE_FALSE.equals(i.kind())
                    ? "True/false statement checked: " + i.prompt() + " (" + i.answer() + ")"
                    : RECALL.equals(i.kind())
                    ? (i.online() ? "Recall question (edited online) checked: " : "Recall question checked: ")
                            + i.prompt() + " (" + i.answer() + ")"
                    : "Link checked: " + i.prompt() + " -> section " + i.section() + ". " + i.sectionTitle();
            out.append("\n- [x] ").append(what.replace('\n', ' ')).append(" {").append(i.kind()).append(':')
                    .append(i.courseId()).append(':').append(i.questionId()).append(':').append(i.sha256())
                    .append("}\n");
        }
        return out.toString();
    }
}
