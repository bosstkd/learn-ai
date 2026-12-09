package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.i18n.ContentLanguage;
import com.learnai.i18n.ContentLocale;
import com.learnai.i18n.TranslationConsistency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Story #130 : la correction ne dépend pas de la langue (fonctions pures). Même score, mêmes questions justes et
 * mêmes identifiants en FR et en EN ; réponses courtes acceptées dans les deux langues, sans casse ni accents ; une
 * réponse juste pour une question ne valide jamais une autre question ; code identique dans les deux langues.
 */
class BilingualGradingTest {

    private static final ExamDefinition.Option A = new ExamDefinition.Option("a", "Network");
    private static final ExamDefinition.Option B = new ExamDefinition.Option("b", "Layer");

    /** Banque bilingue : 1 choix, 1 vrai/faux, 2 réponses courtes dont une accentuée en français. */
    static ExamDefinition bilingualExam() {
        ExamDefinition.Question choice = new ExamDefinition.Question("choice", "What links neurons?", List.of(A, B),
                "a", "Neurons form a network.").withFr(new ExamDefinition.Translation("Qu'est-ce qui relie les neurones ?",
                List.of(new ExamDefinition.Option("a", "Réseau"), new ExamDefinition.Option("b", "Couche")),
                "Les neurones forment un réseau.", List.of()));
        ExamDefinition.Question trueFalse = ExamDefinition.Question.trueFalse("tf", "A list is mutable.", true,
                "Lists can change.").withFr(new ExamDefinition.Translation("Une liste est modifiable.", List.of(),
                "Une liste peut changer.", List.of()));
        ExamDefinition.Question network = ExamDefinition.Question.shortAnswer("network",
                "What do connected neurons form?", List.of("network", "a network"), "They form a network.")
                .withFr(new ExamDefinition.Translation("Que forment des neurones connectés ?", List.of(),
                        "Ils forment un réseau.", List.of("réseau", "un réseau")));
        ExamDefinition.Question layer = ExamDefinition.Question.shortAnswer("layer",
                "What groups neurons side by side?", List.of("layer"), "A layer groups neurons.")
                .withFr(new ExamDefinition.Translation("Qu'est-ce qui regroupe des neurones côte à côte ?", List.of(),
                        "Une couche regroupe des neurones.", List.of("couche")));
        return new ExamDefinition("bilingual", List.of(choice, trueFalse, network, layer));
    }

    @AfterEach
    void closeLocale() {
        ContentLocale.close();
    }

    private static ExamResult gradeIn(ContentLanguage language, Map<String, String> answers) {
        ContentLocale.open(language);
        try {
            ExamDefinition exam = bilingualExam();
            return ExamService.grade(exam, exam.questions().stream().map(ExamDefinition.Question::id).toList(), answers);
        } finally {
            ContentLocale.close();
        }
    }

    @Test
    void theScoreAndTheCorrectQuestionsAreTheSameInBothLanguages() {
        Map<String, String> answers = new LinkedHashMap<>();
        answers.put("choice", "a");
        answers.put("tf", "false");
        answers.put("network", "Reseau");
        answers.put("layer", "layer");
        ExamResult fr = gradeIn(ContentLanguage.FR, answers);
        ExamResult en = gradeIn(ContentLanguage.EN, answers);

        assertThat(fr.correct()).isEqualTo(en.correct()).isEqualTo(3);
        assertThat(fr.scorePercent()).isEqualTo(en.scorePercent());
        assertThat(fr.passed()).isEqualTo(en.passed());
        assertThat(fr.passThresholdPercent()).isEqualTo(en.passThresholdPercent());
        assertThat(fr.corrections()).extracting(ExamResult.Correction::questionId)
                .containsExactlyElementsOf(en.corrections().stream().map(ExamResult.Correction::questionId).toList());
        assertThat(fr.corrections()).extracting(ExamResult.Correction::correct)
                .containsExactlyElementsOf(en.corrections().stream().map(ExamResult.Correction::correct).toList());
        assertThat(fr.corrections()).extracting(ExamResult.Correction::correctOptionId)
                .containsExactlyElementsOf(en.corrections().stream().map(ExamResult.Correction::correctOptionId).toList());
        // seuls les textes changent
        assertThat(fr.corrections().get(0).explanation()).isEqualTo("Les neurones forment un réseau.");
        assertThat(en.corrections().get(0).explanation()).isEqualTo("Neurons form a network.");
        assertThat(fr.corrections().get(2).expectedAnswer()).isEqualTo("réseau");
        assertThat(en.corrections().get(2).expectedAnswer()).isEqualTo("network");
    }

    @Test
    void shortAnswersAreAcceptedInBothLanguagesWithOrWithoutAccentsAndCase() {
        ExamDefinition.Question network = bilingualExam().questions().get(2);
        assertThat(network.accepts("réseau")).isTrue();
        assertThat(network.accepts("reseau")).isTrue();
        assertThat(network.accepts("RÉSEAU")).isTrue();
        assertThat(network.accepts("  Un Réseau. ")).isTrue();
        assertThat(network.accepts("réseau")).isTrue(); // accent combinant (NFD)
        assertThat(network.accepts("Network")).isTrue();
        assertThat(network.accepts("réseaux")).isFalse();
        assertThat(ExamDefinition.normalizeAnswer("Élève Ça")).isEqualTo("eleve ca");
    }

    @Test
    void aValidAnswerForOneQuestionNeverValidatesAnotherQuestion() {
        ExamDefinition exam = bilingualExam();
        ExamDefinition.Question network = exam.questions().get(2);
        ExamDefinition.Question layer = exam.questions().get(3);
        assertThat(layer.accepts("réseau")).isFalse();
        assertThat(layer.accepts("network")).isFalse();
        assertThat(network.accepts("couche")).isFalse();
        assertThat(network.accepts("layer")).isFalse();
        // un libellé d'option traduit n'est pas une réponse : seul l'identifiant compte
        assertThat(exam.questions().get(0).accepts("Réseau")).isFalse();
        ExamResult swapped = gradeIn(ContentLanguage.FR, Map.of("choice", "b", "tf", "true", "network", "couche", "layer", "réseau"));
        assertThat(swapped.corrections()).filteredOn(c -> c.questionId().equals("network") || c.questionId().equals("layer"))
                .extracting(ExamResult.Correction::correct).containsOnly(false);
    }

    @Test
    void theFrenchCodeOfAQuestionMustBeIdenticalToTheEnglishCode() {
        ExamDefinition.Question en = ExamDefinition.Question.shortAnswer("code", "What does this print?\n\n```python\nprint(1)\n```",
                List.of("1"), "It prints one.");
        ExamDefinition.Question same = ExamDefinition.Question.shortAnswer("code", "Qu'affiche ce code ?\n\n```python\nprint(1)\n```",
                List.of("1"), "Il affiche un.");
        ExamDefinition.Question changed = ExamDefinition.Question.shortAnswer("code", "Qu'affiche ce code ?\n\n```python\nprint(2)\n```",
                List.of("1"), "Il affiche un.");
        assertThat(ExamTranslations.merge("exam:x", List.of(en), List.of(same)).questions().get(0).fr().prompt())
                .contains("print(1)");
        assertThatThrownBy(() -> ExamTranslations.merge("exam:x", List.of(en), List.of(changed)))
                .isInstanceOf(TranslationConsistency.TranslationMismatchException.class)
                .hasMessageContaining("exam:x/code: code blocks of the prompt differ");
        assertThat(ExamTranslations.check("exam:x", List.of(en.withFr(new ExamDefinition.Translation(
                changed.prompt(), List.of(), null, List.of())))).errors()).isNotEmpty();
    }
}
