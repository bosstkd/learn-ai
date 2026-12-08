package com.learnai.exam;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamAdminRequests.AdminQuestion;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** Story #111 : conversions et empreinte des questions de rappel stockées (pur). */
public final class RecallQuestions {

    private static final ObjectMapper JSON = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private RecallQuestions() {
    }

    /** Questions au format stocké (format des fichiers). */
    public static List<AdminQuestion> stored(List<ExamDefinition.Question> questions) {
        return questions.stream().map(AdminQuestion::of).toList();
    }

    /** Questions du modèle (stockées : déjà validées). */
    public static List<ExamDefinition.Question> questions(List<AdminQuestion> stored) {
        return stored.stream().map(q -> q.toQuestion(q.id())).toList();
    }

    /** Empreinte SHA-256 (hexadécimal) d'une banque, sur sa forme normalisée. */
    public static String fingerprint(List<AdminQuestion> stored) {
        try {
            byte[] json = JSON.writeValueAsBytes(stored(questions(stored)));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Empreinte d'une banque du modèle. */
    public static String fingerprintOf(List<ExamDefinition.Question> questions) {
        return fingerprint(stored(questions));
    }
}
