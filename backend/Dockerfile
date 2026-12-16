# Contexte de construction = RACINE du dépôt (story #115 : le backend dépend à l'exécution de la bibliothèque
# partagée prose-markdown, contrôle de langue des cours modifiés en ligne) ; .dockerignore racine = liste blanche.
# Étape 1 : compilation. Les tests sont exécutés par la CI et par scripts/deploy.sh avant la construction des images ;
# story #153 : argument de build RUN_TESTS=true (défaut false) => tests Java (prose-markdown + backend, MongoDB en
# mémoire) exécutés ICI avant l'empaquetage : un échec arrête la construction (aucune image), même via
# « docker compose up --build » direct (RUN_TESTS=true docker compose up -d --build). Rapports versionnés en mode
# strict (LEARNAI_TRIAGE_STRICT=1 : un rapport périmé fait échouer au lieu d'être réécrit dans l'image).
# Story #155 : les tests vrai MongoDB (Real*IntegrationTest, *RealMongoIntegrationTest : Testcontainers hors image)
# tournent AUSSI dans l'image, étape real-mongo-tests-true (mongod de l'image REAL_MONGO_IMAGE, défaut mongo:4.4 qui
# fonctionne sans AVX ; les compose passent MONGO_IMAGE). Étape choisie par RUN_TESTS (true|false SEULEMENT) :
# BuildKit ne construit (ni ne télécharge) que l'étape utilisée.
ARG RUN_TESTS=false
ARG REAL_MONGO_IMAGE=mongo:4.4
FROM maven:3.9-eclipse-temurin-17 AS build
ARG RUN_TESTS
WORKDIR /build
# Bibliothèque partagée d'abord (installée dans le dépôt Maven local de l'étape de construction seulement).
COPY prose-markdown/pom.xml prose-markdown/pom.xml
COPY prose-markdown/src prose-markdown/src
RUN mvn -B -q -f prose-markdown/pom.xml -Dmaven.test.skip=true install
COPY backend/pom.xml backend/pom.xml
RUN mvn -B -q -f backend/pom.xml -Dmaven.test.skip=true dependency:go-offline
COPY backend/src backend/src
# Deux fichiers hors backend/ lus par les tests (liste blanche du .dockerignore racine) : la liste des codes d'erreur
# exportée vers le front (ErrorCodeExportTest) et le script de relecture (jeton ITEM_TOKEN, ExpertReviewIntegrationTest).
COPY frontend/src/locales/error-codes.json frontend/src/locales/error-codes.json
COPY scripts/course-review.py scripts/course-review.py
# Story #155 : lanceur des tests vrai MongoDB (le même qu'en CI et sur un poste), utilisé par real-mongo-tests-true.
COPY scripts/real-mongo-tests.sh scripts/real-mongo-tests.sh
RUN if [ "$RUN_TESTS" = "true" ]; then \
        echo "RUN_TESTS=true : tests Java avant l'empaquetage" \
        && LEARNAI_TRIAGE_STRICT=1 mvn -B -q -f prose-markdown/pom.xml test \
        && LEARNAI_TRIAGE_STRICT=1 mvn -B -q -f backend/pom.xml test; \
    else echo "RUN_TESTS=false : tests non exécutés dans l'image (CI, scripts/deploy.sh)"; fi
RUN mvn -B -q -f backend/pom.xml -Dmaven.test.skip=true package

# Étape 1 bis (RUN_TESTS=true) : tests vrai MongoDB contre le mongod de l'image MongoDB, avec le JDK, Maven et le dépôt
# Maven local de l'étape « build » (bibliothèque prose-markdown déjà installée). Un test ignoré ou aucun rapport =
# échec de la construction (aucune image).
FROM ${REAL_MONGO_IMAGE} AS real-mongo-tests-true
ARG RUN_TESTS
COPY --from=build /opt/java/openjdk /opt/java/openjdk
COPY --from=build /usr/share/maven /usr/share/maven
COPY --from=build /root/.m2 /root/.m2
COPY --from=build /build /build
ENV JAVA_HOME=/opt/java/openjdk MAVEN_HOME=/usr/share/maven
ENV PATH=/opt/java/openjdk/bin:/usr/share/maven/bin:$PATH
RUN if [ "$RUN_TESTS" = "true" ]; then \
        echo "RUN_TESTS=true : tests vrai MongoDB ($(mongod --version | head -n 1))" \
        && MONGOD="$(command -v mongod)" REAL_MONGO_MAVEN_PROJECT=backend LEARNAI_TRIAGE_STRICT=1 \
           bash /build/scripts/real-mongo-tests.sh \
        && ls /build/backend/target/surefire-reports/TEST-*Real*.xml >/dev/null \
        && echo "RUN_TESTS=true : $(ls /build/backend/target/surefire-reports/TEST-*Real*.xml | wc -l) classes de tests vrai MongoDB exécutées"; \
    else echo "RUN_TESTS=$RUN_TESTS : tests vrai MongoDB non exécutés"; fi

# RUN_TESTS=false : rien à faire, l'étape « build » est reprise telle quelle.
FROM build AS real-mongo-tests-false

FROM real-mongo-tests-${RUN_TESTS} AS tested

# Étape 2 : exécution
FROM eclipse-temurin:17-jre
RUN useradd --system --uid 1001 app \
    && mkdir -p /var/lib/learnai && chown app /var/lib/learnai && chmod 700 /var/lib/learnai \
    && mkdir -p /var/lib/learnai-proxy && chown app /var/lib/learnai-proxy && chmod 755 /var/lib/learnai-proxy \
    && mkdir -p /var/lib/learnai-sandbox && chown app /var/lib/learnai-sandbox && chmod 700 /var/lib/learnai-sandbox \
    && mkdir -p /var/lib/learnai-runner-secret && chown app /var/lib/learnai-runner-secret \
    && chmod 755 /var/lib/learnai-runner-secret
# Story #61 : /var/lib/learnai-sandbox = file partagée avec le bac à sable (volume sandbox-queue, même propriétaire
# uid 1001 dans les deux images).
WORKDIR /app
# Production : refus de démarrer sans secret JWT (JWT_SECRET, ou JWT_SECRET_FILE généré sur un volume).
ENV JWT_SECRET_REQUIRED=true
# Jar pris APRÈS l'étape de tests choisie : avec RUN_TESTS=true, aucune image sans tests vrai MongoDB réussis.
COPY --from=tested /build/backend/target/learn-ai-backend-*.jar /app/app.jar
USER app
EXPOSE 8080
# Santé : /api/health renvoie 200 quand le backend et MongoDB répondent (bash /dev/tcp : pas de curl requis).
HEALTHCHECK --interval=15s --timeout=5s --start-period=90s --retries=5 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /api/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && head -n 1 <&3 | grep -q ' 200 '"]
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
