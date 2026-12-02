package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.progress.CourseProgress;
import com.learnai.progress.ProgressSource;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RoadmapServiceTest {

    private static final Roadmap ROADMAP = new Roadmap("r", "Roadmap", "desc");

    // Étapes volontairement fournies dans le désordre : le tri se fait sur « order ».
    private static final List<Step> STEPS = List.of(
            new Step("s3", "r", 3, "Third", "d3"),
            new Step("s1", "r", 1, "First", "d1"),
            new Step("s2", "r", 2, "Second", "d2"));

    private static final Map<String, List<Course>> COURSES = Map.of(
            "s1", List.of(course("c12", "s1", 2), course("c11", "s1", 1)),
            "s2", List.of(course("c21", "s2", 1), course("c22", "s2", 2)),
            "s3", List.of(course("c31", "s3", 1)));

    private static Course course(String id, String step, int order) {
        return new Course(id, "r", step, order, "Course " + id, "summary", 30);
    }

    private static RoadmapResponse build(Map<String, ProgressStatus> progress) {
        return RoadmapService.build(ROADMAP, STEPS, COURSES, progress);
    }

    private static List<Status> stepStatuses(RoadmapResponse r) {
        return r.steps().stream().map(RoadmapResponse.StepView::status).toList();
    }

    @Test
    void newLearnerHasFirstStepAvailableAndOthersLocked() {
        RoadmapResponse r = build(Map.of());
        assertThat(r.steps()).extracting(RoadmapResponse.StepView::id).containsExactly("s1", "s2", "s3");
        assertThat(r.steps().get(0).courses()).extracting(RoadmapResponse.CourseView::id).containsExactly("c11", "c12");
        assertThat(stepStatuses(r)).containsExactly(Status.AVAILABLE, Status.LOCKED, Status.LOCKED);
        assertThat(r.steps().get(0).courses()).allMatch(c -> c.status() == Status.AVAILABLE);
        assertThat(r.steps().get(1).courses()).allMatch(c -> c.status() == Status.LOCKED);
        assertThat(r.progress()).isEqualTo(new RoadmapResponse.Progress(0, 5, 0));
    }

    @Test
    void startedCourseMakesStepInProgress() {
        RoadmapResponse r = build(Map.of("c11", ProgressStatus.STARTED));
        assertThat(stepStatuses(r)).containsExactly(Status.IN_PROGRESS, Status.LOCKED, Status.LOCKED);
        assertThat(r.steps().get(0).courses().get(0).status()).isEqualTo(Status.IN_PROGRESS);
        assertThat(r.progress().percent()).isZero();
    }

    @Test
    void validatingAllCoursesOfAStepUnlocksTheNextOne() {
        RoadmapResponse r = build(Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.VALIDATED));
        assertThat(stepStatuses(r)).containsExactly(Status.VALIDATED, Status.AVAILABLE, Status.LOCKED);
        assertThat(r.steps().get(1).courses()).allMatch(c -> c.status() == Status.AVAILABLE);
        assertThat(r.steps().get(0).progress()).isEqualTo(new RoadmapResponse.Progress(2, 2, 100));
        assertThat(r.progress()).isEqualTo(new RoadmapResponse.Progress(2, 5, 40));
    }

    @Test
    void percentIsRoundedDownAndReaches100OnlyWhenEverythingIsValidated() {
        assertThat(RoadmapResponse.Progress.of(49, 50).percent()).isEqualTo(98);
        assertThat(RoadmapResponse.Progress.of(1, 3).percent()).isEqualTo(33);
        assertThat(RoadmapResponse.Progress.of(0, 0).percent()).isZero();

        Map<String, ProgressStatus> all = Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.VALIDATED,
                "c21", ProgressStatus.VALIDATED, "c22", ProgressStatus.VALIDATED, "c31", ProgressStatus.VALIDATED);
        RoadmapResponse r = build(all);
        assertThat(stepStatuses(r)).containsOnly(Status.VALIDATED);
        assertThat(r.progress().percent()).isEqualTo(100);
    }

    @Test
    void progressOnUnknownCoursesIsIgnored() {
        RoadmapResponse r = build(Map.of("removed-course", ProgressStatus.VALIDATED));
        assertThat(r.progress()).isEqualTo(new RoadmapResponse.Progress(0, 5, 0));
    }

    private static List<String> missingCourseIds(RoadmapResponse r, int stepIndex) {
        return r.steps().get(stepIndex).missingPrerequisites().stream()
                .map(RoadmapResponse.Prerequisite::courseId).toList();
    }

    @Test
    void lockedStepsListTheirMissingPrerequisitesInRoadmapOrder() {
        RoadmapResponse r = build(Map.of("c11", ProgressStatus.VALIDATED));
        assertThat(r.steps().get(0).missingPrerequisites()).isEmpty();
        // Étape 2 : cours non validés de l'étape 1.
        assertThat(missingCourseIds(r, 1)).containsExactly("c12");
        assertThat(r.steps().get(1).missingPrerequisites().get(0))
                .isEqualTo(new RoadmapResponse.Prerequisite("s1", "First", "c12", "Course c12"));
        // Étape 3 : il faut d'abord débloquer l'étape 2, puis valider tous ses cours.
        assertThat(missingCourseIds(r, 2)).containsExactly("c12", "c21", "c22");
    }

    @Test
    void stepUnlocksOnlyWhenEveryCourseOfThePreviousStepIsValidated() {
        // Un cours seulement commencé ne suffit pas.
        RoadmapResponse r = build(Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.STARTED));
        assertThat(stepStatuses(r)).containsExactly(Status.IN_PROGRESS, Status.LOCKED, Status.LOCKED);
        assertThat(missingCourseIds(r, 1)).containsExactly("c12");

        r = build(Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.VALIDATED,
                "c21", ProgressStatus.VALIDATED));
        assertThat(stepStatuses(r)).containsExactly(Status.VALIDATED, Status.IN_PROGRESS, Status.LOCKED);
        assertThat(r.steps().get(1).missingPrerequisites()).isEmpty();
        assertThat(missingCourseIds(r, 2)).containsExactly("c22");
    }

    @Test
    void validatingThePreviousStepUnlocksEvenIfAnEarlierOneIsIncomplete() {
        // Règle : seule l'étape immédiatement précédente compte (cas d'une progression antérieure).
        RoadmapResponse r = build(Map.of("c21", ProgressStatus.VALIDATED, "c22", ProgressStatus.VALIDATED));
        assertThat(stepStatuses(r)).containsExactly(Status.AVAILABLE, Status.VALIDATED, Status.AVAILABLE);
        assertThat(r.steps().get(2).missingPrerequisites()).isEmpty();
    }

    @Test
    void firstStepWithoutCoursesIsAvailableButNeverValidated() {
        // Dette « étape sans cours » : une étape vide n'est plus considérée comme validée.
        RoadmapResponse r = RoadmapService.build(ROADMAP,
                List.of(new Step("s1", "r", 1, "Empty", "d"), new Step("s2", "r", 2, "Next", "d")),
                Map.of("s2", List.of(course("c21", "s2", 1))), Map.of());
        assertThat(stepStatuses(r)).containsExactly(Status.AVAILABLE, Status.LOCKED);
        assertThat(r.steps().get(1).courses()).allMatch(c -> c.status() == Status.LOCKED);
        assertThat(r.steps().get(1).missingPrerequisites())
                .containsExactly(RoadmapResponse.Prerequisite.emptyStep("s1", "Empty"));
    }

    @Test
    void coursesValidatedByPlacementCountAsValidatedAndAreFlagged() {
        RoadmapResponse r = RoadmapService.build(ROADMAP, STEPS, COURSES,
                Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.VALIDATED, "c21", ProgressStatus.STARTED),
                java.util.Set.of("c11", "c21"));
        assertThat(stepStatuses(r)).containsExactly(Status.VALIDATED, Status.IN_PROGRESS, Status.LOCKED);
        assertThat(r.steps().get(0).courses()).extracting(RoadmapResponse.CourseView::validatedByPlacement)
                .containsExactly(true, false);
        // Seul un cours VALIDATED peut porter la mention.
        assertThat(r.steps().get(1).courses().get(0).validatedByPlacement()).isFalse();
        assertThat(r.placement()).isNull();
    }

    @Test
    void effectiveProgressDerivesPlacementValidationsFromThePlacementResult() {
        java.time.Instant now = java.time.Instant.now();
        CourseProgress exam = new CourseProgress("u", "c11", ProgressStatus.VALIDATED, now);
        CourseProgress started = new CourseProgress("u", "c21", ProgressStatus.STARTED, now);
        // Ancien format : validé par positionnement, sans progression avant => ne compte pas en apprentissage.
        CourseProgress legacy = new CourseProgress("u", "c22", ProgressStatus.VALIDATED, now, ProgressSource.PLACEMENT);
        RoadmapService.EffectiveProgress e = RoadmapService.effectiveProgress(
                com.learnai.progress.ProgressRoadmapState.learningStatuses(List.of(exam, started, legacy)),
                java.util.Set.of("c11", "c12", "c21"));
        assertThat(e.progress()).isEqualTo(Map.of("c11", ProgressStatus.VALIDATED, "c12", ProgressStatus.VALIDATED,
                "c21", ProgressStatus.VALIDATED));
        // c11 est validé par examen : il ne porte pas la mention « par positionnement ».
        assertThat(e.validatedByPlacement()).containsExactlyInAnyOrder("c12", "c21");

        RoadmapService.EffectiveProgress none = RoadmapService.effectiveProgress(
                com.learnai.progress.ProgressRoadmapState.learningStatuses(List.of(exam, started, legacy)),
                java.util.Set.of());
        assertThat(none.progress()).isEqualTo(Map.of("c11", ProgressStatus.VALIDATED, "c21", ProgressStatus.STARTED));
        assertThat(none.validatedByPlacement()).isEmpty();
    }

    @Test
    void stepWithoutCoursesIsNeverValidatedAndKeepsItsSuccessorsLocked() {
        Map<String, List<Course>> courses = Map.of(
                "s1", List.of(course("c11", "s1", 1)),
                "s3", List.of(course("c31", "s3", 1)));
        RoadmapResponse r = RoadmapService.build(ROADMAP, STEPS, courses, Map.of("c11", ProgressStatus.VALIDATED));

        assertThat(stepStatuses(r)).containsExactly(Status.VALIDATED, Status.AVAILABLE, Status.LOCKED);
        assertThat(r.steps().get(1).courses()).isEmpty();
        assertThat(r.steps().get(1).progress()).isEqualTo(new RoadmapResponse.Progress(0, 0, 0));
        assertThat(r.steps().get(2).prerequisites())
                .containsExactly(new RoadmapResponse.RequiredStep("s2", "Second", false));
        assertThat(r.steps().get(2).courses()).allMatch(c -> c.status() == Status.LOCKED);
        // Le module vide est désigné explicitement parmi les prérequis manquants (plus de liste vide).
        assertThat(r.steps().get(2).missingPrerequisites())
                .containsExactly(RoadmapResponse.Prerequisite.emptyStep("s2", "Second"));
        assertThat(r.steps().get(2).missingPrerequisites().get(0).isEmptyStep()).isTrue();

        RoadmapResponse fresh = RoadmapService.build(ROADMAP, STEPS, courses, Map.of());
        assertThat(stepStatuses(fresh)).containsExactly(Status.AVAILABLE, Status.LOCKED, Status.LOCKED);
        // Ordre du parcours : cours manquant de s1, puis le module vide s2.
        assertThat(fresh.steps().get(2).missingPrerequisites()).containsExactly(
                new RoadmapResponse.Prerequisite("s1", "First", "c11", "Course c11"),
                RoadmapResponse.Prerequisite.emptyStep("s2", "Second"));
    }

    @Test
    void lockedStepAlwaysExplainsWhatIsMissing() {
        // Quelle que soit la combinaison de modules vides, une étape LOCKED a au moins un prérequis manquant.
        Map<String, List<Course>> onlyLast = Map.of("s3", List.of(course("c31", "s3", 1)));
        RoadmapResponse r = RoadmapService.build(ROADMAP, STEPS, onlyLast, Map.of());
        assertThat(r.steps()).filteredOn(s -> s.status() == Status.LOCKED)
                .isNotEmpty()
                .allSatisfy(s -> assertThat(s.missingPrerequisites()).isNotEmpty());
        assertThat(r.steps().get(2).missingPrerequisites()).extracting(RoadmapResponse.Prerequisite::stepId)
                .containsExactly("s1", "s2");
    }

    @Test
    void emptyStepPrerequisiteIsSerialisedWithAnExplicitFlag() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var json = mapper.readTree(mapper.writeValueAsString(RoadmapResponse.Prerequisite.emptyStep("s2", "Second")));
        assertThat(json.get("emptyStep").asBoolean()).isTrue();
        assertThat(json.get("courseId").isNull()).isTrue();
        assertThat(json.get("stepTitle").asText()).isEqualTo("Second");
        var course = mapper.readTree(mapper.writeValueAsString(
                new RoadmapResponse.Prerequisite("s1", "First", "c11", "Course c11")));
        assertThat(course.get("emptyStep").asBoolean()).isFalse();
    }
}
