package com.learnai.course;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import java.util.List;

/** Accès refusé : le module (étape) du cours n'est pas encore débloqué pour l'apprenant. */
public class CourseLockedException extends CodedException {

    private final transient List<Prerequisite> missingPrerequisites;

    public CourseLockedException(List<Prerequisite> missingPrerequisites) {
        super(ErrorCode.COURSE_LOCKED);
        this.missingPrerequisites = List.copyOf(missingPrerequisites);
    }

    public List<Prerequisite> getMissingPrerequisites() {
        return missingPrerequisites;
    }
}
