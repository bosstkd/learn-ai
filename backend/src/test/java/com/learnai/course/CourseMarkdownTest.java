package com.learnai.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class CourseMarkdownTest {

    /** Encadré de fin de section exigé (story #26) : 5 mots comptés (« Key takeaways One Two Three »). */
    static final String KT = "\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n";

    @Test
    void splitsOnLevelTwoHeadingsAndIgnoresThePreamble() {
        List<CourseSection> sections = CourseMarkdown.split("c", """
                # Course title

                Intro ignored.

                ## First part
                Hello **world**.

                ### Sub heading
                More text.
                """ + KT + """

                ## Second part ##
                Bye.
                """ + KT);

        assertThat(sections).extracting(CourseSection::order, CourseSection::title)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "First part"),
                        org.assertj.core.groups.Tuple.tuple(2, "Second part"));
        assertThat(sections.get(0).markdown()).isEqualTo("Hello **world**.\n\n### Sub heading\nMore text.\n");
        assertThat(sections.get(1).markdown()).isEqualTo("Bye.\n");
    }

    @Test
    void headingsInsideFencedCodeBlocksDoNotStartASection() {
        List<CourseSection> sections = CourseMarkdown.split("c", """
                ## Only section
                ```python
                ## a Python comment
                x = 1
                ```
                ~~~
                ## still code
                ### Key takeaways
                ~~~
                """ + KT);

        assertThat(sections).hasSize(1);
        assertThat(sections.get(0).markdown()).contains("## a Python comment", "## still code");
    }

    @Test
    void countsWordsAndReadingTime() {
        assertThat(CourseMarkdown.countWords("Hello, world! `x = 1` | --- ##")).isEqualTo(4);
        assertThat(CourseMarkdown.readingMinutes(1)).isEqualTo(1);
        assertThat(CourseMarkdown.readingMinutes(200)).isEqualTo(1);
        assertThat(CourseMarkdown.readingMinutes(201)).isEqualTo(2);
        assertThat(CourseMarkdown.readingMinutes(CourseMarkdown.MAX_SECTION_WORDS)).isLessThanOrEqualTo(5);

        CourseSection section = CourseMarkdown.split("c", "## Two words\n" + "word ".repeat(393) + KT).get(0);
        assertThat(section.wordCount()).isEqualTo(400);
        assertThat(section.readingMinutes()).isEqualTo(2);
    }

    @Test
    void rejectsSectionsLongerThan800Words() {
        String ok = "## Title\n" + "word ".repeat(CourseMarkdown.MAX_SECTION_WORDS - 6);
        assertThat(CourseMarkdown.split("c", ok + KT).get(0).wordCount()).isEqualTo(800);

        assertThatThrownBy(() -> CourseMarkdown.split("c", ok + " extra" + KT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("801 words");
    }

    @Test
    void rejectsContentWithoutSectionsOrWithAnEmptySection() {
        assertThatThrownBy(() -> CourseMarkdown.split("c", "# Title\nNo sections."))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## Empty\n\n## Next\ntext" + KT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Empty");
    }

    @Test
    void practiceTimeCountsCodeExamplesButNotPlainTextBlocks() {
        String md = """
                # Course

                ## One

                Text.

                ```python
                print("a")
                ```

                ```text
                a
                ```
                """ + KT + """

                ## Two

                ~~~bash
                ```python
                echo "a fence inside another one is not a block"
                ```
                ~~~

                ```
                untagged output
                ```
                """ + KT;
        var sections = CourseMarkdown.split("c", md);
        assertThat(CourseMarkdown.codeExamples(sections.get(0).markdown())).extracting(CourseMarkdown.CodeExample::language)
                .containsExactly("python");
        assertThat(CourseMarkdown.codeExamples(sections.get(1).markdown())).extracting(CourseMarkdown.CodeExample::language)
                .containsExactly("bash");
        // Une ligne de code linéaire chacun (difficulté déduite : easy) : (1 min de base + 1 min) x 0,5.
        assertThat(CourseMarkdown.practiceMinutes(sections)).isEqualTo(2);
        CourseContent content = new CourseContent("c", sections);
        assertThat(content.getPracticeMinutes()).isEqualTo(2);
        assertThat(content.getDurationMinutes()).isEqualTo(CourseMarkdown.totalMinutes(sections));
    }

    private static String block(String info, int lines) {
        StringBuilder code = new StringBuilder("```" + info + "\n");
        for (int i = 0; i < lines; i++) {
            code.append("x = ").append(i).append("\n\n"); // les lignes vides ne comptent pas
        }
        return code.append("```\n").toString();
    }

    private static int practice(String block) {
        return CourseMarkdown.practiceMinutes(CourseMarkdown.split("c", "## S\n\nText.\n\n" + block + KT));
    }

    /** Dette « Estimation de la durée de pratique » : la longueur et la difficulté de l'exemple comptent. */
    @Test
    void practiceTimeGrowsWithTheLengthOfTheExample() {
        assertThat(practice(block("python difficulty=normal", 1))).isEqualTo(2);
        assertThat(practice(block("python difficulty=normal", 5))).isEqualTo(2);
        assertThat(practice(block("python difficulty=normal", 6))).isEqualTo(3);
        assertThat(practice(block("python difficulty=normal", 23))).isEqualTo(6);
        // Plafond de l'estimation automatique.
        assertThat(practice(block("python difficulty=normal", 200)))
                .isEqualTo(CourseMarkdown.MAX_ESTIMATED_PRACTICE_MINUTES);
        // Bloc vide : la base seule.
        assertThat(practice(block("python", 0))).isEqualTo(1);
    }

    /**
     * Dette « difficulté déduite par heuristique » (story #97) : un exemple COURT mais conceptuellement difficile
     * (produit matriciel, softmax, rétropropagation, récursion) n'est plus jugé « easy » ; l'annotation corrige.
     */
    @Test
    void aShortButConceptuallyHardExampleIsNotInferredAsEasy() {
        // Une ligne, aucune structure : avant, « easy ».
        assertThat(CourseMarkdown.inferDifficulty(List.of("scores = q @ k.T / math.sqrt(d)"))).isEqualTo("normal");
        assertThat(CourseMarkdown.inferDifficulty(List.of("weights = softmax(q @ k.T / math.sqrt(d))")))
                .isEqualTo("hard");
        assertThat(CourseMarkdown.inferDifficulty(List.of("loss.backward()", "probs = torch.softmax(logits, -1)")))
                .isEqualTo("hard");
        assertThat(CourseMarkdown.inferDifficulty(List.of("x = values[:, None] - values[None, :]")))
                .isEqualTo("normal");
        // Récursion : la fonction s'appelle elle-même (définition 1 + récursion 1 + contrôle 1).
        assertThat(CourseMarkdown.inferDifficulty(List.of("def fact(n):", "    if n <= 1:", "        return 1",
                "    return n * fact(n - 1)"))).isEqualTo("hard");
        // Appel d'une AUTRE fonction depuis un corps de fonction : pas une récursion.
        assertThat(CourseMarkdown.inferDifficulty(List.of("def helper(x):", "    return x + 1", "def main():",
                "    return helper(2)"))).isEqualTo("normal");
        // Code linéaire sans notion : toujours « easy ».
        assertThat(CourseMarkdown.inferDifficulty(List.of("import numpy as np", "print(np.ones(3))")))
                .isEqualTo("easy");
        // Toujours corrigeable à la main.
        assertThat(practice("```python difficulty=easy\nweights = softmax(q @ k.T)\n```\n")).isEqualTo(1);
        assertThat(practice("```python\nweights = softmax(q @ k.T)\n```\n")).isEqualTo(2 * 2);
    }

    /** Dette « difficulté des exercices déclarée à la main » : sans annotation, elle est déduite du code. */
    @Test
    void withoutAnnotationTheDifficultyIsInferredFromTheStructureOfTheCode() {
        assertThat(CourseMarkdown.inferDifficulty(List.of("import numpy as np", "x = np.zeros(3)",
                "# for comments do not count", "print(x.shape)"))).isEqualTo("easy");
        assertThat(CourseMarkdown.inferDifficulty(List.of("total = 0", "for value in values:",
                "    total += value", "print(total)"))).isEqualTo("normal");
        assertThat(CourseMarkdown.inferDifficulty(List.of("def train(model, batches):",
                "    for batch in batches:", "        if batch is None:", "            continue",
                "        model.step(batch)"))).isEqualTo("hard");
        assertThat(CourseMarkdown.inferDifficulty(List.of("@app.get(\"/health\")", "async def health():",
                "    return {\"status\": \"UP\"}"))).isEqualTo("normal");
        assertThat(CourseMarkdown.inferDifficulty(List.of("squares = [x * x for x in range(10)]")))
                .isEqualTo("normal");
        assertThat(CourseMarkdown.inferDifficulty(List.of())).isEqualTo("easy");

        // Même longueur (4 lignes => 2 min en difficulté normale), durée différente selon la structure.
        assertThat(practice("```python\nimport math\nx = 1\ny = 2\nprint(math.hypot(x, y))\n```\n")).isEqualTo(1);
        assertThat(practice("```python\ndef f(rows):\n    for r in rows:\n        if r:\n            yield r\n```\n"))
                .isEqualTo(4);
        // L'annotation reste prioritaire sur la déduction.
        assertThat(practice("```python difficulty=hard\nimport math\nx = 1\ny = 2\nprint(x)\n```\n")).isEqualTo(4);
        assertThat(CourseMarkdown.codeExamples("```python\nx = 1\n```\n").get(0).difficultyDeclared()).isFalse();
        assertThat(CourseMarkdown.codeExamples("```python difficulty=easy\nx = 1\n```\n").get(0).difficultyDeclared())
                .isTrue();
    }

    /** Story #105 : la déduction dit pourquoi (raisons lues par l'expert dans sa fiche). */
    @Test
    void theInferredDifficultyComesWithItsReasons() {
        assertThat(CourseMarkdown.estimateDifficulty(List.of("x = 1", "print(x)")))
                .isEqualTo(new CourseMarkdown.DifficultyEstimate("easy", 0, List.of()));
        assertThat(CourseMarkdown.estimateDifficulty(List.of("weights = softmax(q @ k.T)")).reasons())
                .containsExactly("concept:linear-algebra", "concept:probability");
        CourseMarkdown.DifficultyEstimate loop = CourseMarkdown.estimateDifficulty(List.of(
                "def total(rows):", "    for r in rows:", "        if r:", "            yield r"));
        assertThat(loop.reasons()).containsExactly("control-flow", "definition", "nesting", "advanced-construct");
        assertThat(loop.difficulty()).isEqualTo("hard");
        // Exemple à difficulté déclarée : les raisons de la déduction restent connues (l'annotation l'emporte).
        CourseMarkdown.CodeExample declared = CourseMarkdown.codeExamples(
                "```python difficulty=easy\nfor x in xs:\n    print(x)\n```\n").get(0);
        assertThat(declared.difficulty()).isEqualTo("easy");
        assertThat(declared.reasons()).containsExactly("control-flow");
        assertThat(declared.code()).containsExactly("for x in xs:", "    print(x)");
    }

    /** Les vrais cours profitent de la déduction : des exemples de chaque niveau, aucun à annoter à la main. */
    @Test
    void theRealCoursesHaveExamplesOfEveryInferredDifficulty() throws Exception {
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        try (var files = java.nio.file.Files.list(java.nio.file.Path.of("src/main/resources/courses"))) {
            for (var file : files.filter(f -> f.toString().endsWith(".md")).toList()) {
                for (CourseMarkdown.CodeExample example : CourseMarkdown.codeExamples(
                        java.nio.file.Files.readString(file))) {
                    counts.merge(example.difficulty(), 1, Integer::sum);
                }
            }
        }
        assertThat(counts).containsKeys("easy", "normal", "hard");
    }

    @Test
    void practiceTimeFollowsTheDeclaredDifficultyOrDuration() {
        assertThat(practice(block("python difficulty=hard", 23))).isEqualTo(12);
        assertThat(practice(block("python difficulty=easy", 23))).isEqualTo(3);
        assertThat(practice(block("python difficulty=easy", 0))).isEqualTo(1);
        assertThat(practice(block("python difficulty=normal", 23))).isEqualTo(6);
        // Durée déclarée par l'auteur : prioritaire (0 = exemple à lire seulement).
        assertThat(practice(block("python practice=25", 3))).isEqualTo(25);
        assertThat(practice(block("python difficulty=hard practice=0", 30))).isZero();
        assertThat(practice(block("text practice=10", 3))).isZero();
    }

    @Test
    void anInvalidPracticeAnnotationIsRejected() {
        assertThatThrownBy(() -> practice(block("python practice=lots", 3)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("practice=lots");
        assertThatThrownBy(() -> practice(block("python practice=999", 3)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("0 to 120");
        assertThatThrownBy(() -> practice(block("python difficulty=extreme", 3)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("easy, normal or hard");
    }

    @Test
    void keyTakeawaysAreExtractedFromTheEndOfEachSection() {
        List<CourseSection> sections = CourseMarkdown.split("c", """
                ## First
                Body with a list:

                - not a takeaway

                ### Key takeaways

                1. Use `x = 1` to **assign**.
                2. A point written
                   on two lines.
                3. $a^2$ is fine.

                ## Second
                Text.

                ### Key takeaways ###
                - One.
                * Two.
                + Three.
                - Four.
                - Five.
                """);

        assertThat(sections.get(0).markdown()).isEqualTo("Body with a list:\n\n- not a takeaway\n");
        assertThat(sections.get(0).keyTakeaways())
                .containsExactly("Use `x = 1` to **assign**.", "A point written on two lines.", "$a^2$ is fine.");
        assertThat(sections.get(1).keyTakeaways()).containsExactly("One.", "Two.", "Three.", "Four.", "Five.");
        // Les points clés font partie du temps de lecture.
        assertThat(sections.get(1).wordCount()).isEqualTo(CourseMarkdown.countWords("Second Text. Key takeaways One. Two. Three. Four. Five."));
    }

    @Test
    void everySectionMustEndWithThreeToFiveKeyTakeaways() {
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## No box\nText."))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No box").hasMessageContaining("must end with a '### Key takeaways' list of 3 to 5");
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## Two\nText.\n### Key takeaways\n- a\n- b\n"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has 2 key takeaways");
        assertThatThrownBy(() -> CourseMarkdown.split("c",
                "## Six\nText.\n### Key takeaways\n- a\n- b\n- c\n- d\n- e\n- f\n"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has 6 key takeaways");
        // Rien d'autre qu'une liste après l'encadré.
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## After\nText.\n" + KT + "\nMore prose."))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("only a list may follow");
        // Un encadré seul ne fait pas une section.
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## Only box\n" + KT))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no content");
        // Un titre dans un bloc de code ne compte pas.
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## Code\n```text\n### Key takeaways\n- a\n- b\n- c\n```\n"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must end with");
        // Une section finale « Key takeaways » (ancien format) n'est plus acceptée.
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## Intro\nText." + KT + "\n## Key takeaways\n- a\n- b\n- c\n"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Section 'Key takeaways'");
    }

    // ------------------------------------------------------------ résumé de leçon (story #41)

    static final String SUMMARY = "# Course\n\n### Lesson summary\n\n- First idea.\n- Second idea.\n- Third idea.\n\n";

    @Test
    void theLessonSummaryIsReadFromThePreamble() {
        String md = "# Course\n\nIntro.\n\n### Lesson summary\n\n- First `idea`.\n1. Second idea\n   continued.\n"
                + "- Third idea.\n- Fourth idea.\n- Fifth idea.\n\n## Part\nText." + KT;

        assertThat(CourseMarkdown.lessonSummary("c", md)).containsExactly("First `idea`.",
                "Second idea continued.", "Third idea.", "Fourth idea.", "Fifth idea.");
        // Le résumé n'appartient à aucune section.
        assertThat(CourseMarkdown.split("c", md)).singleElement()
                .satisfies(s -> assertThat(s.markdown()).doesNotContain("Lesson summary", "First"));
    }

    @Test
    void aLessonSummaryOfThreeToFivePointsIsRequired() {
        String section = "## Part\nText." + KT;
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c", "# Course\n\n" + section))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must start with a '### Lesson summary'");
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c",
                "# Course\n### Lesson summary\n- One.\n- Two.\n" + section))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has 2 lesson summary points");
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c",
                "### Lesson summary\n- 1.\n- 2.\n- 3.\n- 4.\n- 5.\n- 6.\n" + section))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has 6 lesson summary points");
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c",
                "### Lesson summary\n- One.\n- Two.\nSome prose.\n- Three.\n" + section))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("only a list may follow");
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c",
                "### Lesson summary\n- One.\n- Two.\n- one.\n" + section))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("repeats");
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c",
                SUMMARY + "### Lesson summary\n- A.\n- B.\n- C.\n" + section))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two '### Lesson summary'");
        // Placé dans une section : refusé (il doit précéder la première section).
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c",
                "## Part\nText.\n### Lesson summary\n- One.\n- Two.\n- Three.\n" + KT))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("before the first '## ' section");
        // Un titre dans un bloc de code n'est pas le résumé.
        assertThatThrownBy(() -> CourseMarkdown.lessonSummary("c",
                "```\n### Lesson summary\n- One.\n- Two.\n- Three.\n```\n" + section))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must start with");
    }

    @Test
    void theContentKeepsItsLessonSummaryAndRebuildsItsSource() {
        CourseContent content = CourseContent.of("c", SUMMARY + "## Part\nText." + KT, false);
        assertThat(content.getLessonSummary()).containsExactly("First idea.", "Second idea.", "Third idea.");
        assertThatThrownBy(() -> CourseContent.of("c", "## Part\nText." + KT, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Lesson summary");
    }
}
