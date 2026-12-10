package com.learnai.flashcard;

import com.learnai.course.CourseContent;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseSection;
import com.learnai.i18n.LocalizedText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Story #59 : flashcards GÉNÉRÉES AUTOMATIQUEMENT à partir des POINTS CLÉS ({@code ### Key takeaways}) de chaque
 * section des cours (collection {@code course_contents}, texte stocké par langue). Une carte par point clé :
 * <ul>
 *   <li>identifiant {@link Flashcard#takeawayIdOf} = {@code courseId:takeaway-s<section>-<n>} (n à partir de 1) :
 *   stable tant que le point garde sa place (texte corrigé = même carte, historique gardé) ;</li>
 *   <li>recto = titre de la section + le point à TROUS ({@link #cloze}) : rappel actif ;</li>
 *   <li>verso = le point clé complet ; explication = sa place dans le cours.</li>
 * </ul>
 * Comme toutes les cartes, elles n'entrent dans le paquet d'un apprenant qu'une fois le cours VALIDÉ
 * ({@link FlashcardDeck}) et sont planifiées par SM-2 ({@link Sm2}). Calcul pur ({@link #cardsOf(String, List, int)})
 * ; lecture des contenus une fois par chargement du {@link FlashcardSeeder}.
 */
@Component
public class KeyTakeawayFlashcards {

    /** Trou affiché à la place du terme masqué. */
    public static final String BLANK = "_____";
    /** Points de suspension qui remplacent la fin d'un point coupé. */
    static final String ELLIPSIS = "…";
    /** En dessous de ce nombre de mots, un point sans code ni séparateur ne garde que son premier mot. */
    static final int MIN_WORDS_TO_HALVE = 6;

    private static final Pattern CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern SEPARATOR = Pattern.compile("[;:] ");

    private final CourseContentRepository contents;

    @Autowired
    public KeyTakeawayFlashcards(CourseContentRepository contents) {
        this.contents = contents;
    }

    private KeyTakeawayFlashcards() {
        this.contents = null;
    }

    /** Aucune carte de points clés (tests, seeder construit à la main). */
    public static KeyTakeawayFlashcards none() {
        return new KeyTakeawayFlashcards();
    }

    /** Sections de chaque cours (1 lecture de {@code course_contents}) ; vide pour {@link #none()}. */
    public Map<String, List<CourseSection>> sectionsByCourse() {
        Map<String, List<CourseSection>> byCourse = new HashMap<>();
        if (contents != null) {
            for (CourseContent content : contents.findAll()) {
                byCourse.put(content.getId(), content.getSections());
            }
        }
        return byCourse;
    }

    /** Cartes des points clés d'un cours (pur), positions à partir de {@code first}, dans l'ordre des sections. */
    public static List<Flashcard> cardsOf(String courseId, List<CourseSection> sections, int first) {
        List<Flashcard> cards = new ArrayList<>();
        int position = first;
        for (CourseSection section : sections) {
            List<LocalizedText> points = section.keyTakeawaysText();
            LocalizedText title = section.titleText();
            for (int i = 0; i < points.size(); i++) {
                LocalizedText point = points.get(i);
                String en = point.en();
                if (en == null || en.isBlank()) {
                    continue;
                }
                String preferred = firstCode(en);
                LocalizedText front = LocalizedText.of(front(title.en(), cloze(en, preferred)),
                        point.fr() == null ? null : front(title.fr() == null ? title.en() : title.fr(),
                                cloze(point.fr(), preferred)));
                LocalizedText explanation = LocalizedText.of(
                        "Key takeaway " + (i + 1) + " of " + points.size() + " from section " + section.order()
                                + ", \"" + title.en() + "\".",
                        point.fr() == null ? null : "Point clé " + (i + 1) + " sur " + points.size()
                                + " de la section " + section.order() + ", « "
                                + (title.fr() == null ? title.en() : title.fr()) + " ».");
                cards.add(new Flashcard(Flashcard.takeawayIdOf(courseId, section.order(), i + 1), courseId, null,
                        position++, front, point, explanation, null));
            }
        }
        return cards;
    }

    private static String front(String title, String cloze) {
        return title + " — " + cloze;
    }

    /** Premier code en ligne du point (sans les accents graves), {@code null} s'il n'y en a pas. */
    static String firstCode(String text) {
        Matcher m = CODE.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Point clé à trous (pur) :
     * <ol>
     *   <li>il contient le code en ligne {@code preferred} (choisi sur l'anglais, le même en français) ou, à défaut,
     *   un code en ligne : TOUTES ses occurrences remplacées par {@link #BLANK} ;</li>
     *   <li>sinon, séparé par « ; » ou « : » : la première partie suivie de {@link #ELLIPSIS} ;</li>
     *   <li>sinon, la première moitié des mots (au moins {@link #MIN_WORDS_TO_HALVE} mots, sinon le premier mot),
     *   jamais au milieu d'une formule {@code $…$} ni d'un passage en gras.</li>
     * </ol>
     * Le résultat n'est jamais égal au point complet.
     */
    public static String cloze(String text, String preferred) {
        String code = preferred != null && text.contains("`" + preferred + "`") ? preferred : firstCode(text);
        if (code != null) {
            return text.replace("`" + code + "`", BLANK);
        }
        Matcher separator = SEPARATOR.matcher(text);
        if (separator.find() && separator.start() > 0 && words(text.substring(0, separator.start())) >= 2
                && balanced(text.substring(0, separator.start()))) {
            return text.substring(0, separator.start() + 1) + " " + ELLIPSIS;
        }
        String[] words = text.trim().split("\\s+");
        int keep = words.length >= MIN_WORDS_TO_HALVE ? (words.length + 1) / 2 : 1;
        StringBuilder prefix = new StringBuilder();
        int i = 0;
        while (i < words.length && (i < keep || !balanced(prefix.toString()))) {
            if (i > 0) {
                prefix.append(' ');
            }
            prefix.append(words[i++]);
        }
        if (i >= words.length) {
            // texte trop court ou formule jusqu'au bout : seul le premier mot reste visible
            return words[0] + " " + ELLIPSIS;
        }
        return prefix + " " + ELLIPSIS;
    }

    private static int words(String text) {
        return text.isBlank() ? 0 : text.trim().split("\\s+").length;
    }

    /** Ni formule {@code $…$} ni gras {@code **…**} ouvert. */
    private static boolean balanced(String text) {
        long dollars = text.chars().filter(c -> c == '$').count();
        int bold = text.split("\\*\\*", -1).length - 1;
        return dollars % 2 == 0 && bold % 2 == 0;
    }
}
