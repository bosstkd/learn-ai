package com.learnai.roadmap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Graphe de prérequis entre modules (étapes) d'une roadmap.
 * <p>
 * Chaque étape déclare les étapes à valider avant de la débloquer ({@link Step#getPrerequisites()}) ;
 * {@code null} = étape précédente dans l'ordre (parcours linéaire, aucun prérequis pour la première).
 * Un prérequis doit désigner une étape <b>antérieure</b> : le graphe est donc acyclique et l'ordre du parcours
 * en est un tri topologique.
 */
public final class PrerequisiteGraph {

    private final List<Step> ordered;
    private final Map<String, List<String>> prerequisites;

    private PrerequisiteGraph(List<Step> ordered, Map<String, List<String>> prerequisites) {
        this.ordered = ordered;
        this.prerequisites = prerequisites;
    }

    /**
     * @throws IllegalArgumentException identifiant d'étape dupliqué, prérequis inconnu, dupliqué, sur
     *                                  elle-même ou sur une étape postérieure (cycle)
     */
    public static PrerequisiteGraph of(List<Step> steps) {
        List<Step> ordered = steps.stream().sorted(Comparator.comparingInt(Step::getOrder)).toList();
        Map<String, List<String>> prerequisites = new LinkedHashMap<>();
        Set<String> earlier = new HashSet<>();
        String previous = null;
        for (Step step : ordered) {
            if (prerequisites.containsKey(step.getId())) {
                throw new IllegalArgumentException("Duplicate step: " + step.getId());
            }
            List<String> declared = step.getPrerequisites();
            List<String> resolved;
            if (declared == null) {
                resolved = previous == null ? List.of() : List.of(previous);
            } else {
                Set<String> seen = new HashSet<>();
                for (String id : declared) {
                    if (!seen.add(id)) {
                        throw new IllegalArgumentException("Duplicate prerequisite '" + id + "' for step "
                                + step.getId());
                    }
                    if (!earlier.contains(id)) {
                        throw new IllegalArgumentException("Step " + step.getId() + " requires '" + id
                                + "', which is not an earlier step of the roadmap.");
                    }
                }
                resolved = List.copyOf(declared);
            }
            prerequisites.put(step.getId(), resolved);
            earlier.add(step.getId());
            previous = step.getId();
        }
        return new PrerequisiteGraph(ordered, prerequisites);
    }

    /** Étapes dans l'ordre du parcours (tri topologique du graphe). */
    public List<Step> orderedSteps() {
        return ordered;
    }

    /** Prérequis directs de l'étape (vide si aucun ou étape inconnue). */
    public List<String> prerequisitesOf(String stepId) {
        return prerequisites.getOrDefault(stepId, List.of());
    }

    /** Étapes qui dépendent directement de {@code stepId}, dans l'ordre du parcours. */
    public List<String> dependentsOf(String stepId) {
        List<String> dependents = new ArrayList<>();
        prerequisites.forEach((id, required) -> {
            if (required.contains(stepId)) {
                dependents.add(id);
            }
        });
        return dependents;
    }
}
