package com.learnai.glossary;

import java.util.List;

/**
 * Story #140 : réponse du glossaire. {@code term} = terme anglais (la référence, toujours en anglais),
 * {@code englishForms} = formes reconnues, {@code frenchTerm} = équivalent français, {@code definition} = définition
 * dans la langue résolue de la requête (repli anglais noté sous {@code glossary:<id>.definition}).
 */
public record GlossaryResponse(String query, int total, List<Term> terms) {

    public record Term(String id, String term, List<String> englishForms, String frenchTerm, String definition) {

        /** Story #60 : terme avec sa définition ANGLAISE (infobulle des cours : vocabulaire anglais). */
        public static Term inEnglish(Glossary.Entry e) {
            return new Term(e.id(), e.term(), e.englishForms(), e.frenchTerm(), e.definition().en());
        }
    }
}
