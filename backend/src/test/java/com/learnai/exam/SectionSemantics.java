package com.learnai.exam;

import com.learnai.course.CourseSection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Proximité de SENS entre une question et les sections de son cours (story #99), calcul pur utilisé par
 * {@code ExamQualityTest} en complément de {@link SectionRelevance} (mots communs) : analyse sémantique latente
 * (LSA). Le corpus = TOUTES les sections de TOUS les cours (TF-IDF {@code (1 + ln tf) x ln(N/df)}, vecteurs
 * normalisés) est réduit par décomposition en valeurs singulières à {@code rank} « notions » latentes : deux
 * textes sont proches s'ils emploient les mêmes FAMILLES de mots (mots qui apparaissent ensemble dans le corpus),
 * même sans mot en commun ; une section qui cite un terme en passant reste éloignée d'une question sur la notion
 * qu'enseigne une autre section. La question (énoncé + bonne réponse + explication) est projetée dans cet espace
 * et comparée (cosinus) à chaque section de son cours.
 * <p>
 * La SVD passe par la matrice de Gram {@code A.At} (sections x sections, quelques centaines au plus),
 * diagonalisée par la méthode de Jacobi : aucune dépendance, résultat déterministe.
 */
final class SectionSemantics {

    /** Nombre de dimensions latentes par défaut (borné par le nombre de sections du corpus). */
    static final int DEFAULT_RANK = 60;

    private static final Pattern WORD = Pattern.compile("[a-z][a-z0-9_]+");

    private final List<String> courseIds = new ArrayList<>();
    private final Map<String, Integer> firstDocOfCourse = new HashMap<>();
    private final Map<String, Integer> sectionCount = new HashMap<>();
    private final List<Map<String, Double>> docs = new ArrayList<>();
    private final Map<String, Double> idf = new HashMap<>();
    /** Vecteurs propres de A.At (colonnes 0..k-1) et valeurs singulières associées. */
    private final double[][] u;
    private final double[] sigma;
    /** Sections projetées dans l'espace latent (normalisées). */
    private final double[][] projected;

    private SectionSemantics(Map<String, List<CourseSection>> sectionsByCourse, int rank) {
        List<Map<String, Integer>> counts = new ArrayList<>();
        Map<String, Integer> df = new HashMap<>();
        sectionsByCourse.forEach((courseId, sections) -> {
            courseIds.add(courseId);
            firstDocOfCourse.put(courseId, counts.size());
            sectionCount.put(courseId, sections.size());
            for (CourseSection s : sections) {
                Map<String, Integer> tf = termCounts(s.title() + "\n" + s.markdown() + "\n"
                        + String.join("\n", s.keyTakeaways()));
                tf.keySet().forEach(t -> df.merge(t, 1, Integer::sum));
                counts.add(tf);
            }
        });
        int n = counts.size();
        if (n == 0) {
            throw new IllegalArgumentException("empty corpus");
        }
        df.forEach((t, d) -> idf.put(t, Math.log((double) n / d)));
        counts.forEach(tf -> docs.add(weigh(tf)));
        double[][] gram = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = i; j < n; j++) {
                gram[i][j] = gram[j][i] = dot(docs.get(i), docs.get(j));
            }
        }
        double[][] vectors = identity(n);
        double[] values = jacobi(gram, vectors);
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> Double.compare(values[b], values[a]));
        int k = 0;
        while (k < Math.min(rank, n) && values[order[k]] > 1e-9) {
            k++;
        }
        u = new double[n][k];
        sigma = new double[k];
        for (int c = 0; c < k; c++) {
            sigma[c] = Math.sqrt(values[order[c]]);
            for (int r = 0; r < n; r++) {
                u[r][c] = vectors[r][order[c]];
            }
        }
        projected = new double[n][];
        for (int d = 0; d < n; d++) {
            projected[d] = project(docs.get(d));
        }
    }

    /** Espace sémantique de tout le corpus (sections par cours, dans l'ordre des sections). */
    static SectionSemantics of(Map<String, List<CourseSection>> sectionsByCourse, int rank) {
        return new SectionSemantics(new LinkedHashMap<>(sectionsByCourse), rank);
    }

    static SectionSemantics of(Map<String, List<CourseSection>> sectionsByCourse) {
        return of(sectionsByCourse, DEFAULT_RANK);
    }

    /** Dimensions latentes retenues. */
    int rank() {
        return sigma.length;
    }

    /** Proximité (cosinus dans l'espace latent, -1..1) de la question avec chaque section de son cours. */
    double[] similarities(ExamDefinition.Question q, String courseId) {
        return similarities(questionText(q), courseId);
    }

    double[] similarities(String text, String courseId) {
        Integer first = firstDocOfCourse.get(courseId);
        if (first == null) {
            throw new IllegalArgumentException("unknown course " + courseId);
        }
        double[] query = project(weigh(termCounts(text)));
        double[] result = new double[sectionCount.get(courseId)];
        for (int i = 0; i < result.length; i++) {
            result[i] = cosine(query, projected[first + i]);
        }
        return result;
    }

    /** Rang (1 = la plus proche) de la section {@code order} parmi les sections du cours. */
    int rankOf(ExamDefinition.Question q, String courseId, int order) {
        double[] sims = similarities(q, courseId);
        double linked = sims[order - 1];
        int rank = 1;
        for (double s : sims) {
            if (s > linked) {
                rank++;
            }
        }
        return rank;
    }

    /** Texte de la question pris en compte : énoncé, bonne réponse (option juste ou réponses acceptées), explication. */
    static String questionText(ExamDefinition.Question q) {
        String answer = q.isShortAnswer() ? String.join(" ", q.acceptedAnswers())
                : q.isTrueFalse() ? "" : q.options().stream().filter(o -> o.id().equals(q.correctOptionId()))
                        .map(ExamDefinition.Option::label).findFirst().orElse("");
        return q.prompt() + "\n" + answer + "\n" + q.explanation();
    }

    private static Map<String, Integer> termCounts(String text) {
        Map<String, Integer> tf = new HashMap<>();
        Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String w = m.group();
            if (w.length() >= 3 && !SectionRelevance.isStopWord(w)) {
                tf.merge(SectionRelevance.stem(w), 1, Integer::sum);
            }
        }
        return tf;
    }

    /** TF-IDF normalisé ; un terme inconnu du corpus est ignoré. */
    private Map<String, Double> weigh(Map<String, Integer> tf) {
        Map<String, Double> v = new HashMap<>();
        tf.forEach((t, c) -> {
            Double w = idf.get(t);
            if (w != null && w > 0) {
                v.put(t, (1 + Math.log(c)) * w);
            }
        });
        double norm = Math.sqrt(v.values().stream().mapToDouble(x -> x * x).sum());
        if (norm > 0) {
            v.replaceAll((t, x) -> x / norm);
        }
        return v;
    }

    /** Coordonnées latentes d'un vecteur de termes : {@code x.At.u / sigma}. */
    private double[] project(Map<String, Double> x) {
        int n = docs.size();
        double[] toDocs = new double[n];
        for (int d = 0; d < n; d++) {
            toDocs[d] = dot(x, docs.get(d));
        }
        double[] p = new double[sigma.length];
        for (int c = 0; c < sigma.length; c++) {
            double sum = 0;
            for (int d = 0; d < n; d++) {
                sum += toDocs[d] * u[d][c];
            }
            p[c] = sum / sigma[c];
        }
        return p;
    }

    private static double dot(Map<String, Double> a, Map<String, Double> b) {
        Map<String, Double> small = a.size() <= b.size() ? a : b;
        Map<String, Double> large = small == a ? b : a;
        double sum = 0;
        for (Map.Entry<String, Double> e : small.entrySet()) {
            Double other = large.get(e.getKey());
            if (other != null) {
                sum += e.getValue() * other;
            }
        }
        return sum;
    }

    private static double cosine(double[] a, double[] b) {
        double ab = 0;
        double aa = 0;
        double bb = 0;
        for (int i = 0; i < a.length; i++) {
            ab += a[i] * b[i];
            aa += a[i] * a[i];
            bb += b[i] * b[i];
        }
        return aa == 0 || bb == 0 ? 0 : ab / Math.sqrt(aa * bb);
    }

    private static double[][] identity(int n) {
        double[][] m = new double[n][n];
        for (int i = 0; i < n; i++) {
            m[i][i] = 1;
        }
        return m;
    }

    /**
     * Valeurs propres de la matrice symétrique {@code a} (détruite) par rotations de Jacobi cycliques ;
     * {@code v} (identité en entrée) reçoit les vecteurs propres en colonnes.
     */
    static double[] jacobi(double[][] a, double[][] v) {
        int n = a.length;
        for (int sweep = 0; sweep < 100; sweep++) {
            double off = 0;
            for (int p = 0; p < n; p++) {
                for (int q = p + 1; q < n; q++) {
                    off += a[p][q] * a[p][q];
                }
            }
            if (off < 1e-22) {
                break;
            }
            for (int p = 0; p < n; p++) {
                for (int q = p + 1; q < n; q++) {
                    if (Math.abs(a[p][q]) < 1e-15) {
                        continue;
                    }
                    double theta = (a[q][q] - a[p][p]) / (2 * a[p][q]);
                    double t = Math.signum(theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    if (theta == 0) {
                        t = 1;
                    }
                    double c = 1 / Math.sqrt(t * t + 1);
                    double s = t * c;
                    for (int k = 0; k < n; k++) {
                        double akp = a[k][p];
                        double akq = a[k][q];
                        a[k][p] = c * akp - s * akq;
                        a[k][q] = s * akp + c * akq;
                    }
                    for (int k = 0; k < n; k++) {
                        double apk = a[p][k];
                        double aqk = a[q][k];
                        a[p][k] = c * apk - s * aqk;
                        a[q][k] = s * apk + c * aqk;
                    }
                    for (int k = 0; k < n; k++) {
                        double vkp = v[k][p];
                        double vkq = v[k][q];
                        v[k][p] = c * vkp - s * vkq;
                        v[k][q] = s * vkp + c * vkq;
                    }
                }
            }
        }
        double[] values = new double[n];
        for (int i = 0; i < n; i++) {
            values[i] = a[i][i];
        }
        return values;
    }
}
