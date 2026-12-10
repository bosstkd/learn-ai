package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.course.CourseSection;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #59 : flashcards générées à partir des points clés (calcul pur). */
class KeyTakeawayFlashcardsTest {

    private static final String BLANK = KeyTakeawayFlashcards.BLANK;

    @Test
    void theFirstInlineCodeOfAPointIsBlankedEverywhereItAppears() {
        assertThat(KeyTakeawayFlashcards.cloze("A `for` loop walks any sequence; `for` stops at the end.", null))
                .isEqualTo("A " + BLANK + " loop walks any sequence; " + BLANK + " stops at the end.");
    }

    @Test
    void theFrenchVariantBlanksTheSameCodeAsTheEnglishOne() {
        String en = "Use `break` to leave a loop early and `continue` to skip.";
        String fr = "Utilisez `continue` pour passer et `break` pour sortir d'une boucle.";
        String preferred = KeyTakeawayFlashcards.firstCode(en);
        assertThat(preferred).isEqualTo("break");
        assertThat(KeyTakeawayFlashcards.cloze(fr, preferred))
                .isEqualTo("Utilisez `continue` pour passer et " + BLANK + " pour sortir d'une boucle.");
    }

    @Test
    void aPointWithoutCodeKeepsItsFirstClauseBeforeASemicolonOrAColon() {
        assertThat(KeyTakeawayFlashcards.cloze("Python is the interface; fast native code does the maths.", null))
                .isEqualTo("Python is the interface; …");
        assertThat(KeyTakeawayFlashcards.cloze(
                "Indentation is part of the syntax: four spaces group code instead of braces.", null))
                .isEqualTo("Indentation is part of the syntax: …");
    }

    @Test
    void otherwiseTheFirstHalfOfTheWordsIsShownWithoutCuttingAFormulaOrBoldText() {
        assertThat(KeyTakeawayFlashcards.cloze("Use scripts for repeatable work and notebooks for exploration.", null))
                .isEqualTo("Use scripts for repeatable work …");
        assertThat(KeyTakeawayFlashcards.cloze("A gradient $\\nabla f(x) = 0$ marks a stationary point here.", null))
                .isEqualTo("A gradient $\\nabla f(x) = 0$ …");
        assertThat(KeyTakeawayFlashcards.cloze("Short point here.", null)).isEqualTo("Short …");
    }

    @Test
    void neverShowsTheWholePointOnTheFront() {
        for (String point : List.of("One.", "Two words.", "Everything: done", "`x`", "Five words are right here.")) {
            assertThat(KeyTakeawayFlashcards.cloze(point, null)).as(point).isNotEqualTo(point);
        }
    }

    @Test
    void oneCardPerKeyTakeawayInBothLanguagesWithStableIdsAndPositions() {
        CourseSection section = new CourseSection(3, "Control flow", "Body", 100, 1,
                List.of("A `for` loop walks any sequence.", "Python is the interface; native code does the maths."))
                .withFr(new CourseSection.Translation("Contrôle du flux", "Corps",
                        List.of("Une boucle `for` parcourt toute séquence.",
                                "Python est l'interface ; le code natif fait les calculs.")));
        CourseSection english = new CourseSection(4, "Functions", "Body", 100, 1,
                List.of("Define a function with `def`."));

        List<Flashcard> cards = KeyTakeawayFlashcards.cardsOf("python-basics", List.of(section, english), 30);

        assertThat(cards).extracting(Flashcard::id).containsExactly("python-basics:takeaway-s3-1",
                "python-basics:takeaway-s3-2", "python-basics:takeaway-s4-1");
        assertThat(cards).extracting(Flashcard::position).containsExactly(30, 31, 32);
        assertThat(cards).allMatch(Flashcard::takeaway).allMatch(Flashcard::active);
        Flashcard first = cards.get(0);
        assertThat(first.front()).isEqualTo("Control flow — A " + BLANK + " loop walks any sequence.");
        assertThat(first.back()).isEqualTo("A `for` loop walks any sequence.");
        assertThat(first.explanation()).isEqualTo("Key takeaway 1 of 2 from section 3, \"Control flow\".");
        assertThat(first.frontText().fr()).isEqualTo("Contrôle du flux — Une boucle " + BLANK
                + " parcourt toute séquence.");
        assertThat(first.backText().fr()).isEqualTo("Une boucle `for` parcourt toute séquence.");
        assertThat(first.explanationText().fr()).isEqualTo("Point clé 1 sur 2 de la section 3, « Contrôle du flux ».");
        assertThat(cards.get(1).frontText().fr()).isEqualTo("Contrôle du flux — Python est l'interface ; …");
        // Section sans traduction : carte anglaise seule.
        assertThat(cards.get(2).frontText().fr()).isNull();
        assertThat(cards.get(2).front()).isEqualTo("Functions — Define a function with " + BLANK + ".");
    }

    @Test
    void noSourceMeansNoCard() {
        assertThat(KeyTakeawayFlashcards.none().sectionsByCourse()).isEmpty();
        assertThat(Flashcard.takeawayIdOf("c", 1, 2)).isEqualTo("c:takeaway-s1-2");
        assertThat(new Flashcard("c:types", "c", "types", 0, "f", "b", "e").takeaway()).isFalse();
    }
}
