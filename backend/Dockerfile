# Étape 1 : compilation (les tests sont exécutés par la CI avant la construction des images ; ils ne sont pas
# compilés ici : -Dmaven.test.skip=true désactive le profil de leur dépendance ../prose-markdown, hors contexte)
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q -Dmaven.test.skip=true dependency:go-offline
COPY src ./src
RUN mvn -B -q -Dmaven.test.skip=true package

# Étape 2 : exécution
FROM eclipse-temurin:17-jre
RUN useradd --system --uid 1001 app \
    && mkdir -p /var/lib/learnai && chown app /var/lib/learnai && chmod 700 /var/lib/learnai \
    && mkdir -p /var/lib/learnai-proxy && chown app /var/lib/learnai-proxy && chmod 755 /var/lib/learnai-proxy
WORKDIR /app
# Production : refus de démarrer sans secret JWT (JWT_SECRET, ou JWT_SECRET_FILE généré sur un volume).
ENV JWT_SECRET_REQUIRED=true
COPY --from=build /build/target/learn-ai-backend-*.jar /app/app.jar
USER app
EXPOSE 8080
# Santé : /api/health renvoie 200 quand le backend et MongoDB répondent (bash /dev/tcp : pas de curl requis).
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /api/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && head -n 1 <&3 | grep -q ' 200 '"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
