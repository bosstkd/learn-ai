package com.learnai.course;

import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import java.util.List;

/** Accès refusé : le module (étape) du cours n'est pas encore débloqué pour l'apprenant. */
public class CourseLockedException extends RuntimeException {

    private final transient List<Prerequisite> missingPrerequisites;

    public CourseLockedException(List<Prerequisite> missingPrerequisites) {
        super("This course is locked. Validate its prerequisite modules first.");
        this.missingPrerequisites = List.copyOf(missingPrerequisites);
    }

    public List<Prerequisite> getMissingPrerequisites() {
        return missingPrerequisites;
    }
}
