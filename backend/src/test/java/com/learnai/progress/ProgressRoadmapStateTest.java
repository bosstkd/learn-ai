package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.course.SectionReadCounts;
import com.learnai.roadmap.CourseActivity;
import com.learnai.roadmap.ProgressStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ProgressRoadmapStateTest {

    @Test
    void onlyCoursesWithAnOpenedSectionHaveAnActivity() {
        Instant at = Instant.parse("2026-12-01T10:00:00Z");
        CourseProgress opened = new CourseProgress("u", "c1", ProgressStatus.STARTED, at);
        ReflectionTestUtils.setField(opened, "lastSection", 2);
        ReflectionTestUtils.setField(opened, "lastSectionAt", at);
        CourseProgress started = new CourseProgress("u", "c2", ProgressStatus.STARTED, at);

        assertThat(ProgressRoadmapState.activity(List.of(opened, started),
                Map.of("c1", new SectionReadCounts.ReadCount(2, 5))))
                .containsOnlyKeys("c1")
                .containsEntry("c1", new CourseActivity(2, at, 2, 5));
    }

    /** Story #94 : un cours ouvert sans compte connu (contenu absent) = 0 / 0. */
    @Test
    void anOpenedCourseWithoutReadingsCountsZero() {
        Instant at = Instant.parse("2026-12-01T10:00:00Z");
        CourseProgress opened = new CourseProgress("u", "c1", ProgressStatus.STARTED, at);
        ReflectionTestUtils.setField(opened, "lastSection", 1);
        assertThat(ProgressRoadmapState.activity(List.of(opened), Map.of()).get("c1").sectionsRead()).isZero();
    }

    /** Story #94 : seules les sections lues qui existent encore dans le cours sont comptées. */
    @Test
    void readSectionsThatNoLongerExistAreNotCounted() {
        assertThat(SectionReadCounts.count(List.of(1, 2, 3), List.of(1, 3, 4, 7, 3)))
                .isEqualTo(new SectionReadCounts.ReadCount(2, 3));
        assertThat(SectionReadCounts.count(List.of(), List.of(1))).isEqualTo(new SectionReadCounts.ReadCount(0, 0));
    }
}
