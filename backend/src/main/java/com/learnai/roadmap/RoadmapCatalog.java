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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * Cache mémoire de la structure des roadmaps (roadmap, étapes, cours) : elle ne change qu'au chargement
 * ({@link RoadmapSeeder}), alors que le contrôle d'accès d'un cours en a besoin à chaque requête.
 * <p>
 * La durée des cours est complétée par les sources {@link CourseDurations} (contenu : lecture + pratique ; examen),
 * additionnées.
 * <p>
 * Invalidation, valable pour TOUTES les instances du backend :
 * <ul>
 *   <li>{@link #evict()} (appelé par les seeders de roadmap et de contenu après écriture) vide le cache local et
 *   incrémente la version partagée ({@link StructureVersions}, en base) ;</li>
 *   <li>chaque instance relit cette version au plus une fois par {@code app.roadmap.cache-check-interval} (env
 *   {@code ROADMAP_CACHE_CHECK_INTERVAL}, défaut PT10S ; {@code PT0S} = à chaque accès) et vide son cache si elle a
 *   changé : une modification faite par une autre instance (ou en base, suivie de l'incrément de la version) est
 *   donc prise en compte en quelques secondes ;</li>
 *   <li>filet de sécurité : une entrée expire après {@code app.roadmap.cache-ttl} (env {@code ROADMAP_CACHE_TTL},
 *   défaut PT5M ; {@code PT0S} = pas de cache), pour une modification faite en base sans incrémenter la version.</li>
 * </ul>
 * Un numéro de génération empêche qu'une lecture commencée avant une invalidation ne réinsère une structure
 * périmée. Si la version ne peut pas être lue (base indisponible), le cache est conservé et la lecture retentée à
 * l'intervalle suivant.
 */
@Component
public class RoadmapCatalog {

    private static final Logger log = LoggerFactory.getLogger(RoadmapCatalog.class);

    private final RoadmapRepository roadmapRepository;
    private final StepRepository stepRepository;
    private final CourseRepository courseRepository;
    private final List<CourseDurations> durations;
    private final StructureVersions versions;
    private final Clock clock;
    private final Duration ttl;
    private final Duration checkInterval;
    private final Object versionLock = new Object();
    /** Version partagée connue ({@code null} = pas encore lue). */
    private volatile Long knownVersion;
    private volatile Instant nextVersionCheck = Instant.MIN;
    private final AtomicLong generation = new AtomicLong();
    private final Map<String, Entry<Structure>> structures = new ConcurrentHashMap<>();
    private final Map<String, Entry<String>> roadmapOfCourse = new ConcurrentHashMap<>();

    public RoadmapCatalog(RoadmapRepository roadmapRepository, StepRepository stepRepository,
                          CourseRepository courseRepository, List<CourseDurations> durations, StructureVersions versions,
                          Clock clock, @Value("${app.roadmap.cache-ttl:PT5M}") Duration ttl,
                          @Value("${app.roadmap.cache-check-interval:PT10S}") Duration checkInterval) {
        this.roadmapRepository = roadmapRepository;
        this.stepRepository = stepRepository;
        this.courseRepository = courseRepository;
        this.durations = List.copyOf(durations);
        this.versions = versions;
        this.clock = clock;
        this.ttl = ttl;
        this.checkInterval = checkInterval;
    }

    /** Structure immuable d'une roadmap : étapes triées par ordre, cours groupés par étape. */
    public record Structure(Roadmap roadmap, List<Step> steps, Map<String, List<Course>> coursesByStep) {
    }

    private record Entry<T>(T value, Instant expiresAt) {
    }

    /**
     * Structure de la roadmap (4 requêtes indexées si absente du cache : roadmap, étapes, cours, durées du
     * contenu — la durée d'examen vient de la mémoire ; aucune sinon).
     *
     * @throws RoadmapNotFoundException roadmap inconnue
     */
    public Structure structure(String roadmapId) {
        Instant now = clock.instant();
        syncWithSharedVersion(now);
        Entry<Structure> cached = structures.get(roadmapId);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.value();
        }
        long gen = generation.get();
        Roadmap roadmap = roadmapRepository.findById(roadmapId).orElseThrow(RoadmapNotFoundException::new);
        List<Course> allCourses = courseRepository.findByRoadmapIdOrderByOrderAsc(roadmapId);
        List<Step> steps = visibleSteps(stepRepository.findByRoadmapIdOrderByOrderAsc(roadmapId), allCourses);
        List<Course> courses = servedCourses(steps, allCourses);
        Map<String, CourseDuration> byCourse = durationsOf(courses.stream().map(Course::getId).toList());
        Map<String, List<Course>> coursesByStep = courses.stream()
                .map(c -> c.withDuration(byCourse.getOrDefault(c.getId(), CourseDuration.NONE)))
                .collect(Collectors.groupingBy(Course::getStepId, Collectors.toUnmodifiableList()));
        Structure structure = new Structure(roadmap, steps, Map.copyOf(coursesByStep));
        store(structures, roadmapId, structure, gen, now);
        courses.forEach(c -> store(roadmapOfCourse, c.getId(), roadmapId, gen, now));
        return structure;
    }

    /**
     * Étapes vues par les apprenants (story #30, pur) : une étape sans aucun cours PUBLIÉ est masquée si elle a des
     * cours (tous non publiés) ou si elle a été créée en ligne (étape en préparation) ; les prérequis qui la
     * désignent sont retirés des autres étapes (une étape « précédente » implicite devient la précédente visible).
     * Une étape des fichiers sans aucun cours reste visible (jamais validée, comportement de la story #72).
     * Story #153 : une étape RETIRÉE par l'administration ({@link Step#isPublished} faux) est masquée elle aussi,
     * même avec des cours publiés.
     */
    public static List<Step> visibleSteps(List<Step> steps, List<Course> courses) {
        Map<String, List<Course>> byStep = courses.stream().collect(Collectors.groupingBy(Course::getStepId));
        java.util.Set<String> hidden = new java.util.HashSet<>();
        for (Step step : steps) {
            if (publicationOf(step, byStep.getOrDefault(step.getId(), List.of())) != ModulePublication.PUBLISHED) {
                hidden.add(step.getId());
            }
        }
        if (hidden.isEmpty()) {
            return List.copyOf(steps);
        }
        return steps.stream().filter(s -> !hidden.contains(s.getId()))
                .map(s -> s.getPrerequisites() == null || s.getPrerequisites().stream().noneMatch(hidden::contains) ? s
                        : s.with(s.getOrder(), s.getPrerequisites().stream().filter(p -> !hidden.contains(p)).toList()))
                .toList();
    }

    /**
     * Story #153 : état de publication d'un module vu par l'administration (pur) : {@code UNPUBLISHED} = retiré par
     * un admin ; {@code NO_PUBLISHED_COURSE} = publié mais sans cours publié (a des cours, ou créé en ligne) : masqué
     * tant qu'aucune leçon n'est publiée ; {@code PUBLISHED} = visible des apprenants.
     */
    public static ModulePublication publicationOf(Step step, List<Course> ownCourses) {
        if (!step.isPublished()) {
            return ModulePublication.UNPUBLISHED;
        }
        boolean anyPublished = ownCourses.stream().anyMatch(Course::isPublished);
        if (!anyPublished && (!ownCourses.isEmpty() || step.isCreatedOnline())) {
            return ModulePublication.NO_PUBLISHED_COURSE;
        }
        return ModulePublication.PUBLISHED;
    }

    /** Story #153 : cours servis aux apprenants (pur) = cours publiés d'une étape visible ({@code visible}). */
    public static List<Course> servedCourses(List<Step> visible, List<Course> courses) {
        java.util.Set<String> stepIds = visible.stream().map(Step::getId).collect(Collectors.toSet());
        return courses.stream().filter(c -> c.isPublished() && stepIds.contains(c.getStepId())).toList();
    }

    /** Story #153 : état de publication d'un module ({@link #publicationOf}). */
    public enum ModulePublication { PUBLISHED, NO_PUBLISHED_COURSE, UNPUBLISHED }

    private Map<String, CourseDuration> durationsOf(List<String> courseIds) {
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        Map<String, CourseDuration> total = new java.util.HashMap<>();
        for (CourseDurations source : durations) {
            source.durationsByCourse(courseIds).forEach((id, d) -> total.merge(id, d, CourseDuration::plus));
        }
        return total;
    }

    /** Roadmap qui contient le cours (1 requête si absent du cache), vide si le cours est inconnu. */
    public Optional<String> roadmapIdOfCourse(String courseId) {
        Instant now = clock.instant();
        syncWithSharedVersion(now);
        Entry<String> cached = roadmapOfCourse.get(courseId);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return Optional.of(cached.value());
        }
        long gen = generation.get();
        Optional<String> roadmapId = courseRepository.findById(courseId).filter(Course::isPublished)
                .map(Course::getRoadmapId);
        roadmapId.ifPresent(id -> store(roadmapOfCourse, courseId, id, gen, now));
        return roadmapId;
    }

    /**
     * Vide le cache de cette instance et prévient les autres (incrément de la version partagée) : à appeler après
     * toute modification de la structure des roadmaps.
     */
    public void evict() {
        synchronized (versionLock) {
            evictLocally();
            knownVersion = versions.bump();
            nextVersionCheck = clock.instant().plus(checkInterval);
        }
    }

    private void evictLocally() {
        generation.incrementAndGet();
        structures.clear();
        roadmapOfCourse.clear();
    }

    /**
     * Relit la version partagée si l'intervalle de contrôle est écoulé (1 requête par identifiant) et vide le
     * cache local si une autre instance (ou un administrateur) a modifié la structure depuis.
     */
    private void syncWithSharedVersion(Instant now) {
        if (ttl.isZero() || ttl.isNegative() || now.isBefore(nextVersionCheck)) {
            return; // cache désactivé (rien à invalider) ou contrôle récent
        }
        synchronized (versionLock) {
            if (now.isBefore(nextVersionCheck)) {
                return; // contrôlé entre-temps par un autre fil
            }
            nextVersionCheck = now.plus(checkInterval);
            long current;
            try {
                current = versions.current();
            } catch (DataAccessException e) {
                log.warn("Cannot read the shared roadmap structure version, keeping the cache: {}", e.getMessage());
                return;
            }
            if (knownVersion != null && knownVersion != current) {
                log.info("Roadmap structure changed elsewhere (version {} -> {}): cache cleared.", knownVersion, current);
                evictLocally();
            }
            knownVersion = current;
        }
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
