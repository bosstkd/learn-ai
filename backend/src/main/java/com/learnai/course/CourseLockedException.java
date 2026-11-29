package com.learnai.course;

import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import java.util.List;

/** Accès refusé : l'étape du cours n'est pas encore débloquée pour l'apprenant. */
public class CourseLockedException extends RuntimeException {

    private final transient List<Prerequisite> missingPrerequisites;

    public CourseLockedException(List<Prerequisite> missingPrerequisites) {
        super("This course is locked. Validate the previous step first.");
        this.missingPrerequisites = List.copyOf(missingPrerequisites);
    }

    public List<Prerequisite> getMissingPrerequisites() {
        return missingPrerequisites;
    }
}
