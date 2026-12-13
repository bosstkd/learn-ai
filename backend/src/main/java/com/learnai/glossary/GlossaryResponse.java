package com.learnai.glossary;

import java.util.List;

/**
 * Story #140 : réponse du glossaire. {@code term} = terme anglais (la référence, toujours en anglais),
 * {@code englishForms} = formes reconnues, {@code frenchTerm} = équivalent français, {@code frenchForms}
 * (story #145) = formes françaises, {@code definition} = définition
 * dans la langue résolue de la requête (repli anglais noté sous {@code glossary:<id>.definition}).
 */
public record GlossaryResponse(String query, int total, List<Term> terms) {

    public record Term(String id, String term, List<String> englishForms, String frenchTerm, String definition,
                       List<String> frenchForms) {

        public Term {
            frenchForms = frenchForms == null ? List.of() : List.copyOf(frenchForms);
        }

        /** Constructeur d'avant la story #145 (sans formes françaises). */
        public Term(String id, String term, List<String> englishForms, String frenchTerm, String definition) {
            this(id, term, englishForms, frenchTerm, definition, List.of());
        }

        /** Story #60 : terme avec sa définition ANGLAISE (infobulle des cours : vocabulaire anglais). */
        public static Term inEnglish(Glossary.Entry e) {
            return inEnglish(e, false);
        }

        /**
         * Story #145 : idem ; {@code french} (leçon servie en français) => {@code frenchForms} renseignées : le front
         * surligne alors aussi le terme français ; vide sinon (leçon anglaise : formes anglaises seules).
         */
        public static Term inEnglish(Glossary.Entry e, boolean french) {
            return new Term(e.id(), e.term(), e.englishForms(), e.frenchTerm(), e.definition().en(),
                    french ? e.frenchForms() : List.of());
        }
    }
}
