package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #98 : une question renommée garde l'historique de révision de sa flashcard. */
class FlashcardRenamesTest {

    private static Flashcard card(String course, String id, String front) {
        return new Flashcard(Flashcard.idOf(course, id), course, id, 0, front, "back", null);
    }

    @Test
    void aNewCardWithTheFrontOfAVanishedCardOfTheSameCourseTakesItsPlace() {
        List<Flashcard> wanted = List.of(card("c", "types", "What is the type of 3.0?"), card("c", "kept", "Kept?"));
        List<Flashcard> existing = List.of(card("c", "number-types", "what is the type of  3.0"),
                card("c", "kept", "Kept?"));
        assertThat(FlashcardRenames.detect(wanted, existing, Map.of())).containsExactly(Map.entry("c:types",
                "c:number-types"));
    }

    @Test
    void aDeclaredFormerIdWinsEvenWhenTheFrontChanged() {
        List<Flashcard> wanted = List.of(card("c", "types", "Which type does 3.0 have?"));
        List<Flashcard> existing = List.of(card("c", "number-types", "What is the type of 3.0?"),
                card("c", "other", "Which type does 3.0 have?"));
        assertThat(FlashcardRenames.detect(wanted, existing, Map.of("c:types", List.of("c:number-types"))))
                .containsExactly(Map.entry("c:types", "c:number-types"));
    }

    @Test
    void noRenameWhenTheMatchIsAmbiguousCrossesCoursesOrTheOldCardIsStillWanted() {
        // Deux anciennes cartes avec le même recto : aucune reprise.
        assertThat(FlashcardRenames.detect(List.of(card("c", "new", "Same?")),
                List.of(card("c", "a", "Same?"), card("c", "b", "Same?")), Map.of())).isEmpty();
        // Deux nouvelles cartes pour une ancienne : aucune reprise.
        assertThat(FlashcardRenames.detect(List.of(card("c", "x", "Same?"), card("c", "y", "Same?")),
                List.of(card("c", "a", "Same?")), Map.of())).isEmpty();
        // Autre cours.
        assertThat(FlashcardRenames.detect(List.of(card("c", "new", "Same?")), List.of(card("d", "a", "Same?")),
                Map.of())).isEmpty();
        // L'ancienne carte existe toujours dans le catalogue (déclaration erronée ignorée).
        assertThat(FlashcardRenames.detect(List.of(card("c", "new", "New?"), card("c", "a", "Same?")),
                List.of(card("c", "a", "Same?")), Map.of("c:new", List.of("c:a")))).isEmpty();
        // La nouvelle carte existe déjà en base (même retirée) : pas un renommage.
        assertThat(FlashcardRenames.detect(List.of(card("c", "new", "Same?")),
                List.of(card("c", "new", "Same?").retired(Instant.EPOCH), card("c", "a", "Same?")), Map.of()))
                .isEmpty();
    }

    @Test
    void aRetiredCardCanBeTheFormerCard() {
        assertThat(FlashcardRenames.detect(List.of(card("c", "new", "Same?")),
                List.of(card("c", "a", "Same?").retired(Instant.EPOCH)), Map.of()))
                .containsExactly(Map.entry("c:new", "c:a"));
    }

    @Test
    void formerIdsOfExamQuestionsBecomeCardIds() {
        Question renamed = new Question("types", "P", List.of(new Option("a", "A"), new Option("b", "B")), "a", "E",
                ExamDefinition.QuestionType.CHOICE, List.of(), null, List.of("number-types", "kinds"));
        Question plain = new Question("other", "P2", List.of(new Option("a", "A"), new Option("b", "B")), "a", "E");
        assertThat(FlashcardSeeder.declaredFormerIds(new ExamDefinition("c", List.of(renamed, plain))))
                .containsExactly(Map.entry("c:types", List.of("c:number-types", "c:kinds")));
    }

    // --- Story #100 : renommage NON déclaré signalé ---

    @Test
    void aVanishedCardAndANewCardOfTheSameCourseWithoutRenameAreSuspected() {
        List<Flashcard> wanted = List.of(card("c", "types", "Which type does 3.0 have?"), card("c", "kept", "Kept?"),
                card("d", "fresh", "Fresh?"));
        List<Flashcard> existing = List.of(card("c", "number-types", "What is the type of 3.0?"),
                card("c", "kept", "Kept?"), card("e", "gone", "Gone?"),
                card("c", "long-retired", "Old?").retired(Instant.parse("2026-01-01T00:00:00Z")));
        Map<String, String> renames = FlashcardRenames.detect(wanted, existing, Map.of());
        assertThat(renames).isEmpty();
        // c : disparue + nouvelle => suspect ; d : seulement une nouvelle ; e : seulement une disparue.
        assertThat(FlashcardRenames.undeclared(wanted, existing, renames)).containsExactly(
                new FlashcardRenames.Undeclared("c", List.of("c:number-types"), List.of("c:types")));
        // Déclaré (formerIds) : plus aucun suspect.
        Map<String, String> declared = FlashcardRenames.detect(wanted, existing,
                Map.of("c:types", List.of("c:number-types")));
        assertThat(FlashcardRenames.undeclared(wanted, existing, declared)).isEmpty();
    }
}
