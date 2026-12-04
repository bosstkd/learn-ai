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
    private final CourseDurations examDurations = mock(CourseDurations.class);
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

    /** Version partagée simulée (la même pour toutes les « instances » créées par le test). */
    private final SharedVersion shared = new SharedVersion();

    static final class SharedVersion implements StructureVersions {
        private final java.util.concurrent.atomic.AtomicLong version = new java.util.concurrent.atomic.AtomicLong();
        private final java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        private boolean failing;

        @Override
        public long current() {
            reads.incrementAndGet();
            if (failing) {
                throw new org.springframework.dao.DataAccessResourceFailureException("down");
            }
            return version.get();
        }

        @Override
        public long bump() {
            return version.incrementAndGet();
        }
    }

    @BeforeEach
    void setUp() {
        when(roadmaps.findById("r")).thenReturn(Optional.of(new Roadmap("r", "R", "d")));
        when(steps.findByRoadmapIdOrderByOrderAsc("r")).thenReturn(List.of(new Step("s1", "r", 1, "S1", "d")));
        when(courses.findByRoadmapIdOrderByOrderAsc("r")).thenReturn(List.of(c1));
        when(courses.findById("c1")).thenReturn(Optional.of(c1));
        when(durations.durationsByCourse(List.of("c1"))).thenReturn(Map.of("c1", CourseDuration.content(10, 0)));
    }

    private RoadmapCatalog catalog(Duration ttl) {
        return catalog(ttl, Duration.ofSeconds(10));
    }

    private RoadmapCatalog catalog(Duration ttl, Duration checkInterval) {
        return new RoadmapCatalog(roadmaps, steps, courses, List.of(durations, examDurations), shared, clock, ttl,
                checkInterval);
    }

    @Test
    void anEvictionByAnotherInstanceClearsTheCacheAfterTheCheckInterval() {
        RoadmapCatalog here = catalog(Duration.ofMinutes(5));
        RoadmapCatalog other = catalog(Duration.ofMinutes(5)); // autre instance, même base
        RoadmapCatalog.Structure first = here.structure("r");
        assertThat(here.structure("r")).isSameAs(first);

        other.evict(); // l'autre instance a rechargé la structure
        assertThat(shared.version.get()).isEqualTo(1);
        now = now.plusSeconds(5);
        assertThat(here.structure("r")).as("not checked yet").isSameAs(first);

        now = now.plusSeconds(5); // intervalle de contrôle écoulé (bien avant le TTL)
        RoadmapCatalog.Structure reloaded = here.structure("r");
        assertThat(reloaded).isNotSameAs(first);
        assertThat(here.structure("r")).isSameAs(reloaded);
        verify(steps, times(2)).findByRoadmapIdOrderByOrderAsc("r");
    }

    @Test
    void theSharedVersionIsReadAtMostOncePerInterval() {
        RoadmapCatalog catalog = catalog(Duration.ofMinutes(5));
        for (int i = 0; i < 50; i++) {
            catalog.structure("r");
            catalog.roadmapIdOfCourse("c1");
        }
        assertThat(shared.reads.get()).isEqualTo(1);
        now = now.plusSeconds(10);
        catalog.structure("r");
        assertThat(shared.reads.get()).isEqualTo(2);
    }

    @Test
    void aManualVersionBumpIsPickedUpAndALocalEvictionDoesNotEvictTwice() {
        RoadmapCatalog catalog = catalog(Duration.ofMinutes(5), Duration.ZERO); // contrôle à chaque accès
        catalog.structure("r");
        catalog.evict(); // incrémente la version : cette instance la connaît déjà
        catalog.structure("r");
        catalog.structure("r");
        verify(steps, times(2)).findByRoadmapIdOrderByOrderAsc("r");

        shared.version.incrementAndGet(); // modification directe en base + incrément manuel
        catalog.structure("r");
        verify(steps, times(3)).findByRoadmapIdOrderByOrderAsc("r");
    }

    @Test
    void anUnreadableVersionKeepsTheCache() {
        RoadmapCatalog catalog = catalog(Duration.ofMinutes(5));
        RoadmapCatalog.Structure first = catalog.structure("r");
        shared.failing = true;
        now = now.plusSeconds(30);
        assertThat(catalog.structure("r")).isSameAs(first);
        shared.failing = false;
        now = now.plusSeconds(30);
        assertThat(catalog.structure("r")).isSameAs(first); // version inchangée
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
    void courseDurationsAddUpEverySource() {
        Course stored = new Course("c2", "r", "s1", 2, "C2", "s"); // durée non stockée
        when(courses.findByRoadmapIdOrderByOrderAsc("r")).thenReturn(List.of(c1, stored));
        when(durations.durationsByCourse(List.of("c1", "c2")))
                .thenReturn(Map.of("c2", CourseDuration.content(7, 4))); // c1 sans contenu
        when(examDurations.durationsByCourse(List.of("c1", "c2")))
                .thenReturn(Map.of("c2", CourseDuration.exam(5))); // c1 sans examen
        List<Course> loaded = catalog(Duration.ofMinutes(5)).structure("r").coursesByStep().get("s1");
        assertThat(loaded).extracting(Course::getId, Course::getDurationMinutes)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("c1", 0), org.assertj.core.groups.Tuple.tuple("c2", 16));
        assertThat(loaded.get(1).getDuration()).isEqualTo(new CourseDuration(7, 4, 5));
        assertThat(loaded.get(0).getDuration()).isEqualTo(CourseDuration.NONE);
    }
}
