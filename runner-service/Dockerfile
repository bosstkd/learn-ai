# Service interne d'exécution de code Python (story #248). Contexte = runner-service/ (voir .dockerignore).
# Il ne monte PAS le socket Docker : il parle au proxy restreint (service docker-proxy, réseau interne runner-docker).
FROM maven:3.9-eclipse-temurin-17 AS build
ARG RUN_TESTS=false
WORKDIR /build
COPY pom.xml pom.xml
RUN mvn -B -q -Dmaven.test.skip=true dependency:go-offline
COPY src src
RUN if [ "$RUN_TESTS" = "true" ]; then \
        echo "RUN_TESTS=true : tests du service d'exécution" && mvn -B -q test; \
    else echo "RUN_TESTS=false : tests non exécutés dans l'image (CI, devpilot-verify.sh)"; fi
RUN mvn -B -q -Dmaven.test.skip=true package

FROM eclipse-temurin:17-jre
# Journal des conteneurs créés (nettoyage des orphelins après un arrêt brutal) : volume nommé runner-state.
# Story #254 : /run/learnai-runner-secret = volume runner-secret (jeton écrit par le backend, uid 1001) : créé uid 1001
# dans les DEUX images, quel que soit le premier conteneur qui initialise le volume ; monté ici en lecture seule.
RUN useradd --system --uid 1002 runner \
    && mkdir -p /var/lib/learnai-runner && chown runner /var/lib/learnai-runner && chmod 700 /var/lib/learnai-runner \
    && mkdir -p /run/learnai-runner-secret && chown 1001 /run/learnai-runner-secret && chmod 755 /run/learnai-runner-secret
WORKDIR /app
COPY --from=build /build/target/learn-ai-runner-service-*.jar /app/app.jar
ENV RUNNER_PORT=8090 \
    RUNNER_JOURNAL_DIR=/var/lib/learnai-runner
USER runner
EXPOSE 8090
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8090 && printf 'GET /api/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && head -n 1 <&3 | grep -q ' 200 '"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
