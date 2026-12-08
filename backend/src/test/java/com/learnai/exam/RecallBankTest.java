package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.RecallBank.RecallFile;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #110 : règles de la banque de rappel, séparée de l'examen (validées au démarrage). */
class RecallBankTest {

    private static final List<Option> OPTIONS = List.of(new Option("a", "Alpha"), new Option("b", "Beta"));
    private static final ExamDefinition EXAM = new ExamDefinition("c",
            List.of(new Question("e1", "What is the exam asking?", OPTIONS, "a", "Because.").withSection(1)));

    private static Question choice(String id, String prompt, Integer section) {
        return new Question(id, prompt, OPTIONS, "b", "Because.").withSection(section);
    }

    private static void validate(Question... questions) {
        RecallBank.validate(new RecallFile("c", List.of(questions)), "c", EXAM);
    }

    @Test
    void aValidFileIsAccepted() {
        validate(choice("s1-a", "Which one?", 1),
                Question.trueFalse("s1-b", "The sky is blue.", true, "Yes.").withSection(1));
    }

    @Test
    void theRecallBankMustStaySeparateFromTheExam() {
        assertThatThrownBy(() -> validate(choice("s1-a", "  What is the EXAM asking? ", 1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("repeats an exam question");
    }

    @Test
    void aParaphraseOfAnExamQuestionIsRefusedLikeACopy() {
        // Story #112 : mêmes termes dans un autre ordre.
        assertThatThrownBy(() -> validate(choice("s1-a", "The exam is asking what?", 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("paraphrases exam question e1").hasMessageContaining("same wording");
        // Autres mots, même réponse que la question d'examen (option juste « Alpha »).
        assertThatThrownBy(() -> validate(new Question("s1-a", "Which thing does the exam ask about?", OPTIONS, "a",
                "Because.").withSection(1))).hasMessageContaining("paraphrases exam question e1");
    }

    @Test
    void invalidFilesAreRefused() {
        assertThatThrownBy(() -> RecallBank.validate(new RecallFile("x", List.of(choice("s1", "Q?", 1))), "c", EXAM))
                .hasMessageContaining("courseId must match");
        assertThatThrownBy(() -> RecallBank.validate(new RecallFile("c", List.of(choice("s1", "Q?", 1))), "c", null))
                .hasMessageContaining("unknown course");
        assertThatThrownBy(() -> RecallBank.validate(new RecallFile("c", List.of()), "c", EXAM))
                .hasMessageContaining("at least one question");
        assertThatThrownBy(() -> validate(choice("S 1", "Q?", 1))).hasMessageContaining("invalid question id");
        assertThatThrownBy(() -> validate(choice("s1", "Q?", 1), choice("s1", "R?", 1)))
                .hasMessageContaining("duplicate question id");
        assertThatThrownBy(() -> validate(choice("s1", "Q?", null))).hasMessageContaining("needs its section");
        assertThatThrownBy(() -> validate(choice("s1", "Q?", 1), choice("s2", "q?", 2)))
                .hasMessageContaining("duplicate prompt");
        assertThatThrownBy(() -> validate(new Question("s1", "Q?", OPTIONS, "z", "Because.").withSection(1)))
                .hasMessageContaining("correctOptionId");
    }

    @Test
    void questionsAreFoundBySection() {
        RecallBank bank = new RecallBank(java.util.Map.of("c", List.of(choice("s1", "Q?", 1), choice("s2", "R?", 2))));
        assertThat(bank.questionsOfSection("c", 2)).extracting(Question::id).containsExactly("s2");
        assertThat(bank.question("c", "s1")).isPresent();
        assertThat(bank.question("c", "e1")).isEmpty();
        assertThat(RecallBank.none().find("c")).isEmpty();
    }
}
