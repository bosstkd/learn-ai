package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.roadmap.CourseActivity;
import com.learnai.roadmap.ProgressStatus;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ProgressRoadmapStateTest {

    @Test
    void onlyCoursesWithAnOpenedSectionHaveAnActivity() {
        Instant at = Instant.parse("2026-12-01T10:00:00Z");
        CourseProgress opened = new CourseProgress("u", "c1", ProgressStatus.STARTED, at);
        ReflectionTestUtils.setField(opened, "lastSection", 2);
        ReflectionTestUtils.setField(opened, "lastSectionAt", at);
        ReflectionTestUtils.setField(opened, "sectionsRead", 2);
        ReflectionTestUtils.setField(opened, "totalSections", 5);
        CourseProgress started = new CourseProgress("u", "c2", ProgressStatus.STARTED, at);

        assertThat(ProgressRoadmapState.activity(List.of(opened, started)))
                .containsOnlyKeys("c1")
                .containsEntry("c1", new CourseActivity(2, at, 2, 5));
    }
}
