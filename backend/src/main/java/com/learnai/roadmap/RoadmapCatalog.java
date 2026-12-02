package com.learnai.roadmap;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cache mémoire de la structure des roadmaps (roadmap, étapes, cours) : elle ne change qu'au chargement
 * ({@link RoadmapSeeder}), alors que le contrôle d'accès d'un cours en a besoin à chaque requête.
 * <p>
 * La durée des cours est complétée à partir de leur contenu ({@link CourseDurations}, source unique).
 * <p>
 * Invalidation : {@link #evict()} (appelé par les seeders de roadmap et de contenu après écriture) ; une entrée expire aussi après
 * {@code app.roadmap.cache-ttl} (env {@code ROADMAP_CACHE_TTL}, défaut PT5M ; {@code PT0S} = pas de cache) pour
 * prendre en compte une modification faite directement en base. Un numéro de génération empêche qu'une lecture
 * commencée avant {@link #evict()} ne réinsère une structure périmée.
 */
@Component
public class RoadmapCatalog {

    private final RoadmapRepository roadmapRepository;
    private final StepRepository stepRepository;
    private final CourseRepository courseRepository;
    private final CourseDurations durations;
    private final Clock clock;
    private final Duration ttl;
    private final AtomicLong generation = new AtomicLong();
    private final Map<String, Entry<Structure>> structures = new ConcurrentHashMap<>();
    private final Map<String, Entry<String>> roadmapOfCourse = new ConcurrentHashMap<>();

    public RoadmapCatalog(RoadmapRepository roadmapRepository, StepRepository stepRepository,
                          CourseRepository courseRepository, CourseDurations durations, Clock clock,
                          @Value("${app.roadmap.cache-ttl:PT5M}") Duration ttl) {
        this.roadmapRepository = roadmapRepository;
        this.stepRepository = stepRepository;
        this.courseRepository = courseRepository;
        this.durations = durations;
        this.clock = clock;
        this.ttl = ttl;
    }

    /** Structure immuable d'une roadmap : étapes triées par ordre, cours groupés par étape. */
    public record Structure(Roadmap roadmap, List<Step> steps, Map<String, List<Course>> coursesByStep) {
    }

    private record Entry<T>(T value, Instant expiresAt) {
    }

    /**
     * Structure de la roadmap (4 requêtes indexées si absente du cache : roadmap, étapes, cours, durées ;
     * aucune sinon).
     *
     * @throws RoadmapNotFoundException roadmap inconnue
     */
    public Structure structure(String roadmapId) {
        Instant now = clock.instant();
        Entry<Structure> cached = structures.get(roadmapId);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.value();
        }
        long gen = generation.get();
        Roadmap roadmap = roadmapRepository.findById(roadmapId).orElseThrow(RoadmapNotFoundException::new);
        List<Step> steps = List.copyOf(stepRepository.findByRoadmapIdOrderByOrderAsc(roadmapId));
        List<Course> courses = courseRepository.findByRoadmapIdOrderByOrderAsc(roadmapId);
        Map<String, Integer> minutes = courses.isEmpty() ? Map.of()
                : durations.minutesByCourse(courses.stream().map(Course::getId).toList());
        Map<String, List<Course>> coursesByStep = courses.stream()
                .map(c -> c.withDurationMinutes(minutes.getOrDefault(c.getId(), 0)))
                .collect(Collectors.groupingBy(Course::getStepId, Collectors.toUnmodifiableList()));
        Structure structure = new Structure(roadmap, steps, Map.copyOf(coursesByStep));
        store(structures, roadmapId, structure, gen, now);
        courses.forEach(c -> store(roadmapOfCourse, c.getId(), roadmapId, gen, now));
        return structure;
    }

    /** Roadmap qui contient le cours (1 requête si absent du cache), vide si le cours est inconnu. */
    public Optional<String> roadmapIdOfCourse(String courseId) {
        Instant now = clock.instant();
        Entry<String> cached = roadmapOfCourse.get(courseId);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return Optional.of(cached.value());
        }
        long gen = generation.get();
        Optional<String> roadmapId = courseRepository.findById(courseId).map(Course::getRoadmapId);
        roadmapId.ifPresent(id -> store(roadmapOfCourse, courseId, id, gen, now));
        return roadmapId;
    }

    /** Vide le cache : à appeler après toute modification de la structure des roadmaps. */
    public void evict() {
        generation.incrementAndGet();
        structures.clear();
        roadmapOfCourse.clear();
    }

    private <T> void store(Map<String, Entry<T>> cache, String key, T value, long gen, Instant now) {
        if (ttl.isZero() || ttl.isNegative()) {
            return;
        }
        cache.put(key, new Entry<>(value, now.plus(ttl)));
        if (generation.get() != gen) {
            cache.remove(key); // evict() concurrent : la valeur lue peut être périmée
        }
    }
}
