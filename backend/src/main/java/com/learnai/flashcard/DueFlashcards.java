package com.learnai.flashcard;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Session de révision du jour ({@code GET /api/reviews/due}) : {@code dueCount} cartes dues (dont {@code newCount}
 * jamais révisées) des {@code validatedCourses} cours validés de la roadmap {@code roadmapId}. Plafond journalier :
 * au plus {@code newPerDay} nouvelles cartes par jour (toutes roadmaps) ; {@code newLaterCount} nouvelles cartes
 * attendent les jours suivants. {@code timeZone} (story #101) : fuseau qui définit le « jour » de l'apprenant et
 * changement de fuseau en attente (affiché : il ne s'applique qu'au minuit suivant du fuseau actuel).
 * {@code secondsPerCard} / {@code secondsPerCardMeasured} (story #125) : budget par carte de l'estimation de durée,
 * calibré sur les séances enregistrées ({@link ReviewTiming}) ou hypothèse par défaut.
 */
public record DueFlashcards(String roadmapId, int dueCount, int newCount, int validatedCourses,
                            List<CardView> cards, int newLaterCount, int newPerDay, TimeZoneView timeZone,
                            int secondsPerCard, boolean secondsPerCardMeasured, String sessionId) {

    /** Story #126 : sans séance ouverte (11e champ {@code sessionId} null). */
    public DueFlashcards(String roadmapId, int dueCount, int newCount, int validatedCourses, List<CardView> cards,
                         int newLaterCount, int newPerDay, TimeZoneView timeZone, int secondsPerCard,
                         boolean secondsPerCardMeasured) {
        this(roadmapId, dueCount, newCount, validatedCourses, cards, newLaterCount, newPerDay, timeZone,
                secondsPerCard, secondsPerCardMeasured, null);
    }

    public DueFlashcards(String roadmapId, int dueCount, int newCount, int validatedCourses, List<CardView> cards,
                         int newLaterCount, int newPerDay, TimeZoneView timeZone) {
        this(roadmapId, dueCount, newCount, validatedCourses, cards, newLaterCount, newPerDay, timeZone,
                ReviewTiming.DEFAULT_SECONDS_PER_CARD, false);
    }

    public DueFlashcards(String roadmapId, int dueCount, int newCount, int validatedCourses, List<CardView> cards,
                         int newLaterCount, int newPerDay) {
        this(roadmapId, dueCount, newCount, validatedCourses, cards, newLaterCount, newPerDay, null);
    }

    /** Même session avec le budget par carte du calibrage. */
    public DueFlashcards withTiming(ReviewTiming.Calibration timing) {
        return new DueFlashcards(roadmapId, dueCount, newCount, validatedCourses, cards, newLaterCount, newPerDay,
                timeZone, timing.secondsPerCard(), timing.measured(), sessionId);
    }

    /**
     * Story #126 : même session avec la séance de révision ouverte par le serveur ({@code sessionId}, à renvoyer à
     * {@code POST /api/reviews/sessions} en fin de séance).
     */
    public DueFlashcards withSession(String id) {
        return new DueFlashcards(roadmapId, dueCount, newCount, validatedCourses, cards, newLaterCount, newPerDay,
                timeZone, secondsPerCard, secondsPerCardMeasured, id);
    }

    /**
     * Fuseau du jour de révision : {@code zone} (IANA) en vigueur ; {@code pendingZone} = fuseau déclaré par
     * l'appareil qui ne s'appliquera qu'à {@code pendingFrom} ({@code null} sans changement en attente).
     */
    public record TimeZoneView(String zone, String pendingZone, Instant pendingFrom) {

        public static TimeZoneView of(com.learnai.user.LearnerTimeZones.Status status) {
            return new TimeZoneView(status.effective().zone().getId(),
                    status.pending() == null ? null : status.pending().getId(), status.pendingFrom());
        }
    }

    /**
     * Carte à réviser. {@code state} : null si nouvelle ; {@code nextIntervals} : intervalle (jours) qu'attribuerait
     * chaque note (SM-2), affiché sur les boutons ; {@code repeat} : répétition du jour d'une carte notée AGAIN ou
     * HARD (story #94) : intervalles 0 (encore aujourd'hui) pour AGAIN/HARD, intervalle déjà programmé sinon.
     */
    public record CardView(String id, String courseId, String courseTitle, String front, String back,
                           String explanation, boolean isNew, StateView state, Map<Rating, Integer> nextIntervals,
                           boolean repeat, boolean keyTakeaway) {

        /** Story #59 : {@code keyTakeaway} = carte générée à partir d'un point clé (constructeur 10 args = false). */
        public CardView(String id, String courseId, String courseTitle, String front, String back,
                        String explanation, boolean isNew, StateView state, Map<Rating, Integer> nextIntervals,
                        boolean repeat) {
            this(id, courseId, courseTitle, front, back, explanation, isNew, state, nextIntervals, repeat, false);
        }

        static CardView of(FlashcardDeck.DueCard due, String courseTitle, Instant now) {
            return of(due.card(), due.state(), courseTitle, now);
        }

        static CardView of(Flashcard c, ReviewState s, String courseTitle, Instant now) {
            StateView state = s == null ? null
                    : new StateView(s.repetitions(), s.intervalDays(), s.easeFactor(), s.dueAt(), s.lastReviewedAt(),
                            s.lastRating());
            boolean repeat = s != null && s.isRepeat(now);
            Sm2.State sm2 = s == null ? Sm2.State.NEW : s.sm2();
            return new CardView(c.id(), c.courseId(), courseTitle, c.servedFront(), c.servedBack(), c.servedExplanation(),
                    s == null,
                    state, repeat ? Sm2.previewRepeatIntervals(sm2) : Sm2.previewIntervals(sm2), repeat,
                    c.takeaway());
        }
    }

    public record StateView(int repetitions, int intervalDays, double easeFactor, Instant dueAt,
                            Instant lastReviewedAt, Rating lastRating) {
    }
}
