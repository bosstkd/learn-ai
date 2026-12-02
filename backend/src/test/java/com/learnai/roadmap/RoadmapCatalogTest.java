package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RoadmapCatalogTest {

    private final RoadmapRepository roadmaps = mock(RoadmapRepository.class);
    private final StepRepository steps = mock(StepRepository.class);
    private final CourseRepository courses = mock(CourseRepository.class);
    private final CourseDurations durations = mock(CourseDurations.class);
    private Instant now = Instant.parse("2026-12-02T10:00:00Z");
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    };

    private final Course c1 = new Course("c1", "r", "s1", 1, "C1", "s", 10);

    @BeforeEach
    void setUp() {
        when(roadmaps.findById("r")).thenReturn(Optional.of(new Roadmap("r", "R", "d")));
        when(steps.findByRoadmapIdOrderByOrderAsc("r")).thenReturn(List.of(new Step("s1", "r", 1, "S1", "d")));
        when(courses.findByRoadmapIdOrderByOrderAsc("r")).thenReturn(List.of(c1));
        when(courses.findById("c1")).thenReturn(Optional.of(c1));
        when(durations.minutesByCourse(List.of("c1"))).thenReturn(Map.of("c1", 10));
    }

    private RoadmapCatalog catalog(Duration ttl) {
        return new RoadmapCatalog(roadmaps, steps, courses, durations, clock, ttl);
    }

    @Test
    void structureIsReadOnceUntilEvictedOrExpired() {
        RoadmapCatalog catalog = catalog(Duration.ofMinutes(5));
        RoadmapCatalog.Structure first = catalog.structure("r");
        assertThat(catalog.structure("r")).isSameAs(first);
        assertThat(first.coursesByStep().get("s1")).containsExactly(c1);
        assertThat(catalog.roadmapIdOfCourse("c1")).contains("r");
        verify(steps, times(1)).findByRoadmapIdOrderByOrderAsc("r");
        verify(courses, times(0)).findById("c1"); // index rempli par la lecture de la structure

        catalog.evict();
        catalog.structure("r");
        verify(steps, times(2)).findByRoadmapIdOrderByOrderAsc("r");

        now = now.plus(Duration.ofMinutes(5));
        catalog.structure("r");
        verify(steps, times(3)).findByRoadmapIdOrderByOrderAsc("r");
    }

    @Test
    void zeroTtlDisablesTheCacheAndUnknownIdsAreNotCached() {
        RoadmapCatalog catalog = catalog(Duration.ZERO);
        catalog.structure("r");
        catalog.structure("r");
        verify(steps, times(2)).findByRoadmapIdOrderByOrderAsc("r");

        assertThatThrownBy(() -> catalog.structure("unknown")).isInstanceOf(RoadmapNotFoundException.class);
        when(courses.findById("nope")).thenReturn(Optional.empty());
        RoadmapCatalog cached = catalog(Duration.ofMinutes(5));
        assertThat(cached.roadmapIdOfCourse("nope")).isEmpty();
        assertThat(cached.roadmapIdOfCourse("nope")).isEmpty();
        verify(courses, times(2)).findById("nope");
    }

    @Test
    void courseDurationsComeFromTheContentOnly() {
        Course stored = new Course("c2", "r", "s1", 2, "C2", "s"); // durée non stockée
        when(courses.findByRoadmapIdOrderByOrderAsc("r")).thenReturn(List.of(c1, stored));
        when(durations.minutesByCourse(List.of("c1", "c2"))).thenReturn(Map.of("c2", 7)); // c1 sans contenu
        List<Course> loaded = catalog(Duration.ofMinutes(5)).structure("r").coursesByStep().get("s1");
        assertThat(loaded).extracting(Course::getId, Course::getDurationMinutes)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("c1", 0), org.assertj.core.groups.Tuple.tuple("c2", 7));
    }
}
