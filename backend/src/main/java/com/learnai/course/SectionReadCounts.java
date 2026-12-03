package com.learnai.course;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Nombre de sections lues de plusieurs cours (story #94), calculé à partir de la SEULE liste des sections lues
 * ({@code course_section_reads}) et des sections ACTUELLES de chaque cours ({@code course_contents}, projection sur
 * les numéros de section : le Markdown n'est pas lu) : 2 requêtes, aucune si la liste est vide. Une section lue
 * qui n'existe plus (contenu modifié) n'est pas comptée. Composant sans dépendance de service : utilisable par
 * l'implémentation de {@code roadmap.LearnerProgress} sans cycle de beans.
 */
@Component
public class SectionReadCounts {

    private final MongoTemplate mongo;

    public SectionReadCounts(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Sections lues / sections du cours. */
    public record ReadCount(int sectionsRead, int totalSections) {
    }

    /** Compte par cours ; un cours sans contenu = 0 / 0. */
    public Map<String, ReadCount> of(String userId, Collection<String> courseIds) {
        if (courseIds.isEmpty()) {
            return Map.of();
        }
        List<String> ids = List.copyOf(new HashSet<>(courseIds));
        List<String> keys = ids.stream().map(id -> CourseReading.key(userId, id)).toList();
        Map<String, List<Integer>> read = new HashMap<>();
        for (CourseReading r : mongo.find(Query.query(Criteria.where("_id").in(keys)), CourseReading.class)) {
            read.put(r.courseId(), r.readSections() == null ? List.of() : r.readSections());
        }
        Query contents = Query.query(Criteria.where("_id").in(ids));
        contents.fields().include("sections.order");
        Map<String, List<Integer>> orders = new HashMap<>();
        for (Document content : mongo.find(contents, Document.class, "course_contents")) {
            List<Integer> numbers = new ArrayList<>();
            Object sections = content.get("sections");
            if (sections instanceof List<?> list) {
                for (Object section : list) {
                    if (section instanceof Document d && d.get("order") instanceof Number n) {
                        numbers.add(n.intValue());
                    }
                }
            }
            orders.put(content.getString("_id"), numbers);
        }
        Map<String, ReadCount> counts = new HashMap<>();
        for (String id : ids) {
            counts.put(id, count(orders.getOrDefault(id, List.of()), read.getOrDefault(id, List.of())));
        }
        return counts;
    }

    /** Sections lues parmi les sections existantes (fonction pure). */
    public static ReadCount count(Collection<Integer> existing, Collection<Integer> read) {
        Set<Integer> sections = new HashSet<>(existing);
        int done = (int) new HashSet<>(read).stream().filter(sections::contains).count();
        return new ReadCount(done, sections.size());
    }
}
