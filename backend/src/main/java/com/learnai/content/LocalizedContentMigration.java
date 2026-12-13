package com.learnai.content;

import com.learnai.course.CourseContent;
import com.learnai.exam.ExamMergeConflict;
import com.learnai.exam.ExamQuestion;
import com.learnai.exam.ExamQuestionRevision;
import com.learnai.flashcard.Flashcard;
import com.learnai.migration.DataMigration;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.Roadmap;
import com.learnai.roadmap.Step;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #128 : migration {@code 014-localized-content} (version de schéma inscrite dans {@code schema_migrations}).
 * Convertit chaque TEXTE de contenu encore stocké en chaîne en {@code {en: "..."}} ({@code LocalizedText}) et chaque
 * liste de réponses acceptées en {@code {en: [...]}} ({@code LocalizedList}) : roadmaps, étapes, cours, contenus
 * (Markdown source, résumé, sections : titre, Markdown, points clés), questions d'examen (énoncé, libellés des
 * options, explication, réponses acceptées), journal des révisions des questions ({@code content}), flashcards.
 * Identifiants, options (identifiants), bonnes réponses et code restent tels quels.
 * <p>
 * Dans le MÊME traitement : empreintes {@code sourceSha256} des questions recalculées (d'après la version du
 * fichier inscrite au journal, ou le contenu si la question n'a pas été modifiée en base) et journal des révisions
 * réindexé ({@code _id = clé|empreinte}, {@code fingerprint}, conflits en attente). La forme canonique d'un texte
 * sans variante française étant l'ancienne chaîne, les empreintes sont identiques : l'import suivant ne voit ni
 * modification en base, ni nouvelle version, ni conflit (aucun WARN {@code overwrittenEdits}, aucune révision).
 * <p>
 * IDEMPOTENTE : une valeur déjà convertie est laissée ; rejouée, elle ne modifie rien (0 document). Rejouable à la
 * main en retirant son entrée du journal (copie restaurée : {@code scripts/localized-migration-test.sh}).
 */
@Component
public class LocalizedContentMigration implements DataMigration {

    public static final String ID = "014-localized-content";

    private static final Logger log = LoggerFactory.getLogger(LocalizedContentMigration.class);

    private final MongoTemplate mongo;

    public LocalizedContentMigration(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        int changed = 0;
        changed += convert(Roadmap.class, List.of("title", "description"));
        changed += convert(Step.class, List.of("title", "description"));
        changed += convert(Course.class, List.of("title", "summary"));
        changed += convertContents();
        changed += convertDocuments(mongo.getCollectionName(Flashcard.class),
                d -> textFields(d, List.of("front", "back", "explanation")));
        changed += convertDocuments(mongo.getCollectionName(ExamQuestion.class), LocalizedContentMigration::question);
        changed += convertDocuments(mongo.getCollectionName(ExamQuestionRevision.class), d -> {
            Object content = d.get("content");
            if (content instanceof Document c && question(c)) {
                return true;
            }
            return false;
        });
        changed += refingerprint();
        return changed;
    }

    private int convert(Class<?> type, List<String> fields) {
        return convertDocuments(mongo.getCollectionName(type), d -> textFields(d, fields));
    }

    private int convertContents() {
        return convertDocuments(mongo.getCollectionName(CourseContent.class), d -> {
            boolean changed = textFields(d, List.of("markdown"));
            changed |= textList(d, "lessonSummary");
            if (d.get("sections") instanceof List<?> sections) {
                for (Object s : sections) {
                    if (s instanceof Document section) {
                        changed |= textFields(section, List.of("title", "markdown"));
                        changed |= textList(section, "keyTakeaways");
                    }
                }
            }
            return changed;
        });
    }

    /** Champs d'une question (document brut) : modifie le document, vrai s'il a changé (pur). */
    static boolean question(Document d) {
        boolean changed = textFields(d, List.of("prompt", "explanation"));
        if (d.get("options") instanceof List<?> options) {
            for (Object o : options) {
                if (o instanceof Document option) {
                    changed |= textFields(option, List.of("label"));
                }
            }
        }
        Object accepted = d.get("acceptedAnswers");
        if (accepted instanceof List<?> list) {
            d.put("acceptedAnswers", new Document("en", new ArrayList<>(list)));
            changed = true;
        }
        return changed;
    }

    /** Chaînes des champs {@code fields} -> {@code {en}} (pur). */
    static boolean textFields(Document d, List<String> fields) {
        boolean changed = false;
        for (String field : fields) {
            if (d.get(field) instanceof String text) {
                d.put(field, new Document("en", text));
                changed = true;
            }
        }
        return changed;
    }

    /** Éléments chaînes de la liste {@code field} -> {@code {en}} (pur). */
    static boolean textList(Document d, String field) {
        if (!(d.get(field) instanceof List<?> list) || list.stream().noneMatch(v -> v instanceof String)) {
            return false;
        }
        List<Object> converted = new ArrayList<>();
        list.forEach(v -> converted.add(v instanceof String text ? new Document("en", text) : v));
        d.put(field, converted);
        return true;
    }

    private interface Conversion {
        boolean apply(Document d);
    }

    /** Parcourt la collection ; chaque document changé est réécrit (même {@code _id}). */
    private int convertDocuments(String collection, Conversion conversion) {
        int changed = 0;
        for (Document d : mongo.getCollection(collection).find()) {
            if (conversion.apply(d)) {
                mongo.getCollection(collection).replaceOne(new Document("_id", d.get("_id")), d);
                changed++;
            }
        }
        if (changed > 0) {
            log.info("Localized content migration: {} document(s) of {} converted to {{en}}.", changed, collection);
        }
        return changed;
    }

    /**
     * Recalcule les empreintes (pur côté calcul, écritures ciblées) : révisions (identifiant et {@code fingerprint}
     * = empreinte actuelle du contenu), conflits qui les citent, puis {@code sourceSha256} des questions.
     */
    private int refingerprint() {
        int changed = 0;
        Map<String, String> renamed = new HashMap<>(); // ancien id de révision -> nouveau
        Map<String, ExamQuestionRevision> revisionsById = new HashMap<>();
        String revisionCollection = mongo.getCollectionName(ExamQuestionRevision.class);
        for (ExamQuestionRevision r : mongo.findAll(ExamQuestionRevision.class)) {
            String fingerprint = r.content().fingerprint();
            String id = ExamQuestionRevision.idOf(r.questionKey(), fingerprint);
            if (!fingerprint.equals(r.fingerprint()) || !id.equals(r.id())) {
                ExamQuestionRevision moved = new ExamQuestionRevision(id, r.questionKey(), r.courseId(), fingerprint,
                        r.origin(), r.content(), r.recordedAt());
                if (!mongo.exists(Query.query(Criteria.where("_id").is(id)), ExamQuestionRevision.class)) {
                    mongo.insert(moved);
                }
                mongo.remove(Query.query(Criteria.where("_id").is(r.id())), revisionCollection);
                renamed.put(r.id(), id);
                changed++;
                revisionsById.put(id, moved);
            } else {
                revisionsById.put(r.id(), r);
            }
        }
        for (Map.Entry<String, String> e : renamed.entrySet()) {
            changed += (int) mongo.updateMulti(Query.query(Criteria.where("databaseRevisionId").is(e.getKey())),
                    Update.update("databaseRevisionId", e.getValue()), ExamMergeConflict.class).getModifiedCount();
        }
        Map<String, String> oldToNew = new HashMap<>(); // clé|ancienne empreinte -> nouvelle empreinte
        renamed.forEach((oldId, newId) -> oldToNew.put(oldId, newId.substring(newId.lastIndexOf('|') + 1)));
        for (ExamQuestion q : mongo.findAll(ExamQuestion.class)) {
            String source = newSource(q, oldToNew, revisionsById);
            if (!Objects.equals(source, q.sourceSha256())) {
                changed += (int) mongo.updateFirst(Query.query(Criteria.where("_id").is(q.id())),
                        Update.update("sourceSha256", source), ExamQuestion.class).getModifiedCount();
            }
        }
        return changed;
    }

    /**
     * Nouvelle empreinte de fichier d'une question (pur) : version du fichier au journal (réindexée) si connue ;
     * sinon, question non modifiée en base (ancienne empreinte = empreinte d'avant la story du contenu) =>
     * empreinte actuelle du contenu ; sinon inchangée.
     */
    static String newSource(ExamQuestion q, Map<String, String> oldToNew,
                            Map<String, ExamQuestionRevision> revisionsById) {
        String old = q.sourceSha256();
        if (old == null) {
            return null;
        }
        String moved = oldToNew.get(ExamQuestionRevision.idOf(q.id(), old));
        if (moved != null) {
            return moved;
        }
        if (revisionsById.containsKey(ExamQuestionRevision.idOf(q.id(), old))) {
            return old;
        }
        return old.equals(q.legacyFingerprint()) ? q.fingerprint() : old;
    }
}
