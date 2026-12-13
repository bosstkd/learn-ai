package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Story #129 : dans chaque leçon française, chaque terme technique du glossaire est suivi du terme anglais entre
 * parenthèses à sa première occurrence uniquement.
 */
class TechnicalTermsTest {

    static final Path GLOSSARY = Path.of("src/main/resources/i18n/glossary-fr.txt");
    static final Path FRENCH_COURSES = Path.of("src/main/resources/i18n/fr/courses");
    static final Path ENGLISH_COURSES = Path.of("src/main/resources/courses");

    static TechnicalTerms glossary() throws IOException {
        return TechnicalTerms.parse(Files.readString(GLOSSARY, StandardCharsets.UTF_8));
    }

    private static final TechnicalTerms SAMPLE = TechnicalTerms.parse("""
            # commentaire
            réseau de neurones|réseaux de neurones = neural network
            classe = class|classes
            """);

    @Test
    void everyShippedFrenchLessonFollowsTheTechnicalTermsRule() throws IOException {
        TechnicalTerms terms = glossary();
        assertThat(terms.terms()).isNotEmpty();
        Map<String, TechnicalTerms.Lesson> lessons = new TreeMap<>();
        try (Stream<Path> files = Files.list(FRENCH_COURSES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".md")).sorted().toList()) {
                String id = file.getFileName().toString().replaceAll("\\.md$", "");
                lessons.put(id, new TechnicalTerms.Lesson(Files.readString(file, StandardCharsets.UTF_8),
                        Files.readString(ENGLISH_COURSES.resolve(id + ".md"), StandardCharsets.UTF_8)));
            }
        }
        assertThat(lessons).as("at least one French lesson is shipped").isNotEmpty();
        // Story #139/#141 : glossaire + termes annotés en gras (de la leçon et des autres leçons qui emploient le
        // terme anglais) + aucune annotation sans gras d'un terme inconnu
        // Story #160 : rapport des décisions en attente, lu par scripts/term-senses.py (écrit AVANT l'assertion).
        writeDecisionReport(terms.pendingDecisions(lessons));
        List<String> issues = new ArrayList<>();
        terms.issues(lessons).values().forEach(issues::addAll);
        assertThat(issues).isEmpty();
        // Story #147/#154 : présomptions d'autre sens (chacune tranchée par une ligne écrite du glossaire).
        terms.senseChecks(lessons).stream().filter(TechnicalTerms.SenseCheck::otherSense)
                .forEach(c -> System.out.println("Shared term presumed used in another sense: " + c));
    }

    @Test
    void theFirstOccurrenceCarriesTheEnglishTermAndOnlyIt() {
        String ok = """
                # Titre

                ## Les réseaux de neurones

                Un réseau de neurones (neural network) apprend. Les réseaux de neurones apprennent aussi.
                Une classe (class) regroupe ; les classes héritent.
                """;
        assertThat(SAMPLE.issues("c", ok)).isEmpty();
        assertThat(SAMPLE.issues("c", ok.replace(" (neural network)", "")))
                .containsExactly("course:c: first \"réseau de neurones\" must be followed by (neural network)");
        assertThat(SAMPLE.issues("c", ok.replace("les classes héritent", "les classes (classes) héritent")))
                .containsExactly("course:c: \"classes\" repeats the English term after its first occurrence");
    }

    @Test
    void headingsCodeAndTheLessonSummaryAreIgnoredAndLineBreaksTolerated() {
        String md = """
                # Une classe

                ### Lesson summary

                - Une classe regroupe des données.

                ## Classes

                ```python
                # une classe sans parenthèses
                class A: pass
                ```

                Le mot `classe` en code. Une classe
                (class) commence ici ; puis une classe.
                """;
        assertThat(SAMPLE.issues("c", md)).isEmpty();
    }

    @Test
    void aMalformedGlossaryIsRejected() {
        assertThatThrownBy(() -> TechnicalTerms.parse("réseau de neurones"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final String ENGLISH = """
            # Title

            ## Layers

            A neural network stacks layers. The stride moves the filter; the weights are learned.
            """;

    @Test
    void annotatedTermsAreHarvestedFromTheLessonWhenTheEnglishLessonUsesThem() {
        String fr = """
                # Titre

                ## Couches

                Un réseau de neurones (neural network) empile des **couches (layers)**. Le **pas (stride)** déplace
                le **filtre (filter)** ; les **poids (weights)** sont appris. Un **chat (cat)** n'est pas un terme.
                """;
        assertThat(TechnicalTerms.annotated(fr, ENGLISH)).extracting(TechnicalTerms.Term::french)
                .containsExactly(List.of("couches"), List.of("pas"), List.of("filtre"), List.of("poids"));
        assertThat(SAMPLE.lessonIssues("c", fr, ENGLISH)).isEmpty();
    }

    @Test
    void anAnnotatedTermMustBeAnnotatedAtItsFirstOccurrenceInItsLessonOnly() {
        String late = """
                # Titre

                ## Couches

                Les poids changent. Les **poids (weights)** sont appris, puis les poids (weights) convergent.
                """;
        assertThat(SAMPLE.lessonIssues("c", late, ENGLISH)).containsExactly(
                "course:c: first \"poids\" must be followed by (weights)",
                "course:c: \"poids\" repeats the English term after its first occurrence",
                "course:c: \"poids\" repeats the English term after its first occurrence");
        // la règle d'un terme annoté ne vaut que pour SA leçon : « pas » courant ailleurs ne compte pas
        assertThat(SAMPLE.issues("c", "## S\n\nCe n'est pas grave.\n")).isEmpty();
    }

    @Test
    void exclusionsAndNestedOccurrencesAreNotChecked() {
        TechnicalTerms terms = TechnicalTerms.parse("""
                analyse en composantes principales = principal component analysis
                !pas = stride
                """);
        String fr = """
                # Titre

                ## ACP

                L'**analyse en composantes principales (principal component analysis)** trouve les **composantes
                principales (principal components)**. Le **pas (stride)** compte ; ce n'est pas tout.
                """;
        String en = "## PCA\n\nPrincipal component analysis finds principal components. The stride.\n";
        assertThat(terms.excluded()).hasSize(1);
        assertThat(terms.lessonIssues("c", fr, en)).isEmpty();
    }

    // Story #141 : récolte élargie

    @Test
    void anAnnotationWithTheBoldOnTheFrenchTermOnlyIsHarvestedToo() {
        String fr = "# T\n\n## S\n\nLe **pas** (stride) avance ; le pas suivant aussi.\n";
        assertThat(TechnicalTerms.annotated(fr, ENGLISH)).extracting(TechnicalTerms.Term::english)
                .containsExactly(List.of("stride"));
        assertThat(SAMPLE.lessonIssues("c", fr, ENGLISH)).isEmpty();
    }

    @Test
    void anAnnotationWithoutBoldOfAnUnknownTermIsReported() {
        String fr = """
                # Titre

                ## Couches

                Un réseau de neurones (neural network) empile des couches (layers) ; les **poids (weights)** sont
                appris. Le filtre (CT) et la formule (x - h) ne sont pas des annotations : 0 (filter) non plus.
                """;
        TechnicalTerms known = SAMPLE.with(TechnicalTerms.annotated(fr, ENGLISH));
        // glossaire (neural network) et terme en gras (weights) couverts ; sigle, formule, code ignorés
        assertThat(TechnicalTerms.unbolded(fr, ENGLISH, known)).containsExactly("layers");
        assertThat(SAMPLE.issues(Map.of("c", new TechnicalTerms.Lesson(fr, ENGLISH)))).containsEntry("c", List.of(
                "course:c: \"(layers)\" annotates a term that is neither in bold nor in the glossary: write "
                        + "**terme (layers)** (or add it to the glossary)"));
    }

    @Test
    void aTermAnnotatedInSeveralLessonsIsCheckedInEveryLessonThatUsesItsEnglishTerm() {
        String annotatedA = "# A\n\n## S\n\nLes **poids (weights)** sont appris.\n";
        String annotatedB = "# B\n\n## S\n\nDes **poids (weights)** partagés.\n";
        String plain = "# C\n\n## S\n\nLes poids changent.\n";
        String english = "## S\n\nThe weights are learned.\n";
        Map<String, List<String>> shared = SAMPLE.issues(new TreeMap<>(Map.of(
                "a", new TechnicalTerms.Lesson(annotatedA, english),
                "b", new TechnicalTerms.Lesson(annotatedB, english),
                "c", new TechnicalTerms.Lesson(plain, english),
                // leçon anglaise sans « weights » : le terme ne s'y impose pas
                "d", new TechnicalTerms.Lesson(plain, "## S\n\nThe values change.\n"))));
        assertThat(shared.get("a")).isEmpty();
        assertThat(shared.get("b")).isEmpty();
        assertThat(shared.get("c")).containsExactly("course:c: first \"poids\" must be followed by (weights) "
                + "(term annotated in bold in a, b; too little context to tell the senses apart; if this lesson uses "
                + "it in another sense, add \"!c: poids = weights\" to i18n/glossary-fr.txt, or run "
                + "scripts/term-senses.py decide c \"weights\" other)");
        assertThat(shared.get("d")).isEmpty();

        // annoté dans UNE seule leçon : la règle ne vaut que pour elle
        Map<String, List<String>> single = SAMPLE.issues(new TreeMap<>(Map.of(
                "a", new TechnicalTerms.Lesson(annotatedA, english),
                "c", new TechnicalTerms.Lesson(plain, english))));
        assertThat(single.get("c")).isEmpty();
    }

    @Test
    void theLessonsOwnAnnotationWinsOverASharedTermWithTheSameEnglishTerm() {
        String english = "## S\n\nScaling matters.\n";
        String a = "# A\n\n## S\n\nLa **mise à l'échelle (scaling)** compte.\n";
        String b = "# B\n\n## S\n\nLa **mise à l'échelle (scaling)** aussi.\n";
        String own = "# C\n\n## S\n\nLe **passage à l'échelle (scaling)** ; la mise à l'échelle ensuite.\n";
        Map<String, List<String>> issues = SAMPLE.issues(new TreeMap<>(Map.of(
                "a", new TechnicalTerms.Lesson(a, english), "b", new TechnicalTerms.Lesson(b, english),
                "c", new TechnicalTerms.Lesson(own, english))));
        assertThat(issues.get("c")).isEmpty();
    }

    // Story #143 : terme partagé employé dans un autre sens

    @Test
    void aLessonExclusionWithdrawsASharedTermFromThatLessonOnly() {
        String annotatedA = "# A\n\n## S\n\nLes **poids (weights)** sont appris.\n";
        String annotatedB = "# B\n\n## S\n\nDes **poids (weights)** partagés.\n";
        // c : « weights » au sens des haltères, « poids » sans annotation ; d : même usage, sans exclusion
        String plain = "# C\n\n## S\n\nSoulever des poids.\n";
        String english = "## S\n\nThe weights are learned.\n";
        TechnicalTerms terms = TechnicalTerms.parse("""
                classe = class
                !c: poids = weights
                """);
        assertThat(terms.lessonExclusions()).extracting(TechnicalTerms.LessonExclusion::courseId)
                .containsExactly("c");
        assertThat(terms.excluded()).isEmpty();
        assertThat(terms.terms()).hasSize(1);
        Map<String, List<String>> issues = terms.issues(new TreeMap<>(Map.of(
                "a", new TechnicalTerms.Lesson(annotatedA, english),
                "b", new TechnicalTerms.Lesson(annotatedB, english),
                "c", new TechnicalTerms.Lesson(plain, english),
                "d", new TechnicalTerms.Lesson(plain, english))));
        assertThat(issues.get("c")).isEmpty();
        assertThat(issues.get("d")).hasSize(1).first().asString().contains("!d: poids = weights");
        assertThat(issues.get("a")).isEmpty();
    }

    @Test
    void anUnusedLessonExclusionIsReported() {
        String english = "## S\n\nThe weights are learned.\n";
        String a = "# A\n\n## S\n\nLes **poids (weights)** sont appris.\n";
        TechnicalTerms terms = TechnicalTerms.parse("""
                !ghost: poids = weights
                !b: pondération = weights
                """);
        Map<String, List<String>> issues = terms.issues(new TreeMap<>(Map.of(
                "a", new TechnicalTerms.Lesson(a, english),
                "b", new TechnicalTerms.Lesson("# B\n\n## S\n\nDes **poids (weights)**.\n", english))));
        // ghost : leçon inconnue ; b : forme française différente du terme partagé
        assertThat(issues.get("a")).isEmpty();
        assertThat(issues.get("ghost")).containsExactly("course:ghost: exclusion \"!ghost: poids = weights\" "
                + "excludes no shared term of this lesson: remove it");
        assertThat(issues.get("b")).containsExactly("course:b: exclusion \"!b: pondération = weights\" excludes no "
                + "shared term of this lesson: remove it");
    }

    @Test
    void aGlobalExclusionIsNotMistakenForALessonExclusion() {
        TechnicalTerms terms = TechnicalTerms.parse("!statistique = statistic\n");
        assertThat(terms.excluded()).hasSize(1);
        assertThat(terms.lessonExclusions()).isEmpty();
    }

    // Story #147 : détection automatique du sens d'un terme partagé

    private static final String NEURAL = "Each layer multiplies its input by learned weights, adds a bias and applies "
            + "an activation; gradient descent updates the weights of the neural network during training to reduce "
            + "the loss on every batch of examples.";
    private static final String GYM = "At the gym, lift heavy weights slowly: barbells, dumbbells and kettlebells "
            + "build muscle strength when athletes repeat exercises with good posture and rest between sets.";

    private static Map<String, TechnicalTerms.Lesson> senseLessons(String frenchC, String englishC) {
        return new TreeMap<>(Map.of(
                "a", new TechnicalTerms.Lesson("# A\n\n## S\n\nLes **poids (weights)** sont appris.\n",
                        "## S\n\n" + NEURAL + "\n"),
                "b", new TechnicalTerms.Lesson("# B\n\n## S\n\nDes **poids (weights)** partagés.\n",
                        "## S\n\n" + NEURAL.replace("Each layer", "A dense layer") + "\n"),
                "c", new TechnicalTerms.Lesson(frenchC, "## S\n\n" + englishC + "\n")));
    }

    @Test
    void aSharedTermUsedInAnotherSenseIsDetectedWithoutAManualExclusion() {
        String plain = "# C\n\n## S\n\nSoulever des poids lourds.\n";
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons(plain, GYM);
        // Story #154 : la présomption n'est plus une décision silencieuse : écart qui propose les deux lignes.
        assertThat(SAMPLE.issues(lessons).get("c")).singleElement().asString()
                .contains("presumed used in another sense").contains("never decides alone")
                .contains("\"!c: poids = weights\" (other sense)").contains("\"=c: poids = weights\" (same sense");
        List<TechnicalTerms.SenseCheck> checks = SAMPLE.senseChecks(lessons);
        assertThat(checks).singleElement().satisfies(c -> {
            assertThat(c.courseId()).isEqualTo("c");
            assertThat(c.english()).isEqualTo("weights");
            assertThat(c.annotatedIn()).containsExactly("a", "b");
            assertThat(c.comparable()).isTrue();
            assertThat(c.similarity()).isLessThan(TechnicalTerms.MIN_SENSE_SIMILARITY);
            assertThat(c.otherSense()).isTrue();
        });
    }

    @Test
    void aSharedTermUsedInTheSameSenseIsStillRequired() {
        String plain = "# C\n\n## S\n\nLes poids changent.\n";
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons(plain,
                NEURAL.replace("Each layer", "A convolutional layer"));
        assertThat(SAMPLE.issues(lessons).get("c")).singleElement().asString()
                .contains("must be followed by (weights)").contains("context similarity")
                .contains("same sense presumed").contains("!c: poids = weights");
        assertThat(SAMPLE.senseChecks(lessons)).singleElement()
                .satisfies(c -> assertThat(c.otherSense()).isFalse());
    }

    @Test
    void theTranslatorCitingTheEnglishTermOverridesTheContextHeuristic() {
        // Contexte anglais différent, mais la leçon française cite « (weights) » : même sens, règle appliquée.
        String cited = "# C\n\n## S\n\nSoulever des poids. Les poids (weights) reviennent.\n";
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons(cited, GYM);
        assertThat(SAMPLE.senseChecks(lessons)).singleElement().satisfies(c -> {
            assertThat(c.annotatedHere()).isTrue();
            assertThat(c.otherSense()).isFalse();
        });
        assertThat(SAMPLE.issues(lessons).get("c")).isNotEmpty();
    }

    @Test
    void aManualLessonExclusionStillWinsAndIsCountedAsUsed() {
        TechnicalTerms terms = TechnicalTerms.parse("""
                classe = class
                !c: poids = weights
                """);
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons("# C\n\n## S\n\nLes poids changent.\n",
                NEURAL.replace("Each layer", "A convolutional layer"));
        assertThat(terms.issues(lessons).values().stream().flatMap(List::stream)).isEmpty();
        assertThat(terms.senseChecks(lessons)).isEmpty(); // exclusion manuelle : aucun contrôle de sens
    }

    @Test
    void storyOneFiftyFourAWrittenOtherSenseDecisionSettlesThePresumption() {
        TechnicalTerms terms = TechnicalTerms.parse("""
                classe = class
                !c: poids = weights
                """);
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons("# C\n\n## S\n\nSoulever des poids lourds.\n", GYM);
        assertThat(terms.issues(lessons).values().stream().flatMap(List::stream)).isEmpty();
    }

    @Test
    void storyOneFiftyFourAWrittenSameSenseConfirmationRequiresTheTermDespiteTheHeuristic() {
        TechnicalTerms terms = TechnicalTerms.parse("""
                classe = class
                =c: poids = weights
                """);
        assertThat(terms.senseConfirmations()).singleElement()
                .satisfies(c -> assertThat(c.line()).isEqualTo("=c: poids = weights"));
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons("# C\n\n## S\n\nSoulever des poids lourds.\n", GYM);
        assertThat(terms.senseChecks(lessons)).singleElement() // l'heuristique se trompe : autre sens présumé…
                .satisfies(c -> assertThat(c.otherSense()).isTrue());
        assertThat(terms.issues(lessons).get("c")).singleElement().asString() // … la décision écrite l'emporte
                .contains("must be followed by (weights)");
        Map<String, TechnicalTerms.Lesson> fixed = senseLessons(
                "# C\n\n## S\n\nSoulever des poids (weights) lourds.\n", GYM);
        assertThat(terms.issues(fixed).values().stream().flatMap(List::stream)).isEmpty();
    }

    @Test
    void storyOneFiftyFourAUselessOrUnscopedConfirmationIsRejected() {
        TechnicalTerms terms = TechnicalTerms.parse("""
                classe = class
                =c: gradient = gradient
                """);
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons("# C\n\n## S\n\nLes poids (weights) changent.\n",
                NEURAL.replace("Each layer", "A convolutional layer"));
        assertThat(terms.issues(lessons).get("c")).anySatisfy(i -> assertThat(i)
                .contains("confirmation \"=c: gradient = gradient\" confirms no shared term of this lesson"));
        assertThatThrownBy(() -> TechnicalTerms.parse("=poids = weights"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("without a course id");
    }

    @Test
    void storyOneFiftyFourEveryShippedOtherSensePresumptionHasAWrittenDecision() throws IOException {
        TechnicalTerms terms = glossary();
        Map<String, TechnicalTerms.Lesson> lessons = new TreeMap<>();
        try (Stream<Path> files = Files.list(FRENCH_COURSES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".md")).toList()) {
                String id = file.getFileName().toString().replaceAll("\\.md$", "");
                lessons.put(id, new TechnicalTerms.Lesson(Files.readString(file, StandardCharsets.UTF_8),
                        Files.readString(ENGLISH_COURSES.resolve(id + ".md"), StandardCharsets.UTF_8)));
            }
        }
        // Les présomptions restantes sont toutes couvertes par une confirmation écrite (les exclusions retirent le
        // terme avant tout contrôle de sens) : aucune n'est tranchée par la seule heuristique.
        terms.senseChecks(lessons).stream().filter(TechnicalTerms.SenseCheck::otherSense).forEach(c ->
                assertThat(terms.senseConfirmations()).as(c.toString())
                        .anyMatch(x -> x.courseId().equals(c.courseId())
                                && x.term().english().contains(c.english())));
        assertThat(terms.lessonExclusions()).extracting(TechnicalTerms.LessonExclusion::line).contains(
                "!llm-how-llms-work: paramètres = parameters",
                "!ml-regression-classification: mise à l'échelle|passage à l'échelle = scaling",
                "!ml-unsupervised: mise à l'échelle|passage à l'échelle = scaling");
    }

    /** Story #160 : rapport lu par {@code scripts/term-senses.py} (calcul de {@code inputsSha256} identique). */
    static final Path DECISION_REPORT = Path.of("target/shared-term-decisions.json");
    static final Path RESOURCES = Path.of("src/main/resources");

    static String inputsSha256() throws IOException {
        List<Path> files = new ArrayList<>();
        files.add(GLOSSARY);
        for (Path dir : List.of(FRENCH_COURSES, ENGLISH_COURSES)) {
            try (Stream<Path> list = Files.list(dir)) {
                list.filter(f -> f.toString().endsWith(".md")).forEach(files::add);
            }
        }
        List<String> lines = new ArrayList<>();
        for (Path f : files) {
            lines.add(RESOURCES.relativize(f).toString().replace('\\', '/') + ":" + sha256(Files.readAllBytes(f)));
        }
        java.util.Collections.sort(lines);
        return sha256((String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void writeDecisionReport(List<TechnicalTerms.SenseDecision> decisions) throws IOException {
        List<Map<String, Object>> items = new ArrayList<>();
        for (TechnicalTerms.SenseDecision d : decisions) {
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("courseId", d.courseId());
            item.put("english", d.english());
            item.put("french", d.french());
            item.put("presumption", d.presumption().name());
            item.put("similarity", d.similarity());
            item.put("comparable", d.comparable());
            item.put("annotatedIn", List.copyOf(d.annotatedIn()));
            item.put("otherSenseLine", d.otherSenseLine());
            item.put("sameSenseLine", d.sameSenseLine());
            items.add(item);
        }
        Map<String, Object> report = new java.util.LinkedHashMap<>();
        report.put("format", "learnai-shared-term-decisions/1");
        report.put("inputsSha256", inputsSha256());
        report.put("decisions", items);
        Files.createDirectories(DECISION_REPORT.getParent());
        new com.fasterxml.jackson.databind.ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValue(DECISION_REPORT.toFile(), report);
    }

    @Test
    void storyOneSixtyAPresumedOtherSenseIsAPendingDecisionWithBothLines() {
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons("# C\n\n## S\n\nSoulever des poids lourds.\n", GYM);
        assertThat(SAMPLE.issues(lessons).get("c")).singleElement().asString()
                .contains("scripts/term-senses.py decide c \"weights\" other|same");
        assertThat(SAMPLE.pendingDecisions(lessons)).singleElement().satisfies(d -> {
            assertThat(d.courseId()).isEqualTo("c");
            assertThat(d.english()).isEqualTo("weights");
            assertThat(d.presumption()).isEqualTo(TechnicalTerms.Presumption.OTHER_SENSE);
            assertThat(d.annotatedIn()).containsExactly("a", "b");
            assertThat(d.otherSenseLine()).isEqualTo("!c: poids = weights");
            assertThat(d.sameSenseLine()).isEqualTo("=c: poids = weights");
        });
        // La ligne proposée, ajoutée au glossaire, tranche : plus aucune décision en attente ni écart.
        TechnicalTerms decided = TechnicalTerms.parse("classe = class\n!c: poids = weights\n");
        assertThat(decided.pendingDecisions(lessons)).isEmpty();
        assertThat(decided.issues(lessons).values().stream().flatMap(List::stream)).isEmpty();
    }

    @Test
    void storyOneSixtyAnOtherSenseMissedByTheHeuristicIsAPendingDecisionToo() {
        // Le contexte anglais ressemble (même sens présumé) mais le traducteur n'annote pas : l'heuristique a pu
        // rater un autre sens ; la décision est proposée et l'outil peut l'écrire.
        Map<String, TechnicalTerms.Lesson> lessons = senseLessons("# C\n\n## S\n\nLes poids changent.\n",
                NEURAL.replace("Each layer", "A convolutional layer"));
        assertThat(SAMPLE.issues(lessons).get("c")).singleElement().asString()
                .contains("scripts/term-senses.py decide c \"weights\" other");
        assertThat(SAMPLE.pendingDecisions(lessons)).singleElement().satisfies(d -> {
            assertThat(d.presumption()).isEqualTo(TechnicalTerms.Presumption.SAME_SENSE);
            assertThat(d.comparable()).isTrue();
            assertThat(d.otherSenseLine()).isEqualTo("!c: poids = weights");
            assertThat(d.sameSenseLine()).isNull();
        });
        TechnicalTerms excluded = TechnicalTerms.parse("classe = class\n!c: poids = weights\n");
        assertThat(excluded.pendingDecisions(lessons)).isEmpty();
        // Annoter la leçon (même sens) solde aussi la décision.
        Map<String, TechnicalTerms.Lesson> annotated = senseLessons(
                "# C\n\n## S\n\nLes poids (weights) changent.\n", NEURAL.replace("Each layer", "A convolutional layer"));
        assertThat(SAMPLE.pendingDecisions(annotated)).isEmpty();
    }

    @Test
    void storyOneSixtyNoShippedLessonWaitsForASenseDecision() throws IOException {
        Map<String, TechnicalTerms.Lesson> lessons = new TreeMap<>();
        try (Stream<Path> files = Files.list(FRENCH_COURSES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".md")).toList()) {
                String id = file.getFileName().toString().replaceAll("\\.md$", "");
                lessons.put(id, new TechnicalTerms.Lesson(Files.readString(file, StandardCharsets.UTF_8),
                        Files.readString(ENGLISH_COURSES.resolve(id + ".md"), StandardCharsets.UTF_8)));
            }
        }
        assertThat(glossary().pendingDecisions(lessons)).isEmpty();
        assertThat(inputsSha256()).matches("[0-9a-f]{64}");
    }

    @Test
    void theContextSimilarityComparesTheWordsAroundTheTerm() {
        assertThat(TechnicalTerms.contextSimilarity("weights", NEURAL, NEURAL)).isCloseTo(1.0,
                org.assertj.core.data.Offset.offset(1e-9));
        assertThat(TechnicalTerms.contextSimilarity("weights", NEURAL, GYM)).isLessThan(
                TechnicalTerms.MIN_SENSE_SIMILARITY);
        assertThat(TechnicalTerms.contextSimilarity("weights", "no such term here", NEURAL)).isZero();
    }
}
