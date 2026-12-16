package com.learnai.exercise;

/**
 * Story #254 : client DIRECT de runner-service (sans repli), distinct du {@link PythonRunClient} principal (qui se
 * replie sur le bac à sable) : sert à l'exercice noté ({@link RunnerCodeRunner}) et au repli lui-même.
 */
public record RunnerServiceClient(PythonRunClient client) {
}
