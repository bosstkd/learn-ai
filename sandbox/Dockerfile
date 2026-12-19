# Bac à sable d'exécution Python des exercices de code (story #61). Contexte = sandbox/ (voir .dockerignore).
# Étape 1 : tests de sécurité du bac à sable (argument RUN_TESTS=true, défaut false : la CI et devpilot-verify.sh les
# exécutent déjà) ; un échec arrête la construction.
FROM python:3.12-slim AS build
ARG RUN_TESTS=false
WORKDIR /build
COPY harness.py judge_protocol.py sandbox_server.py ./
COPY tests tests
RUN if [ "$RUN_TESTS" = "true" ]; then \
        echo "RUN_TESTS=true : tests du bac à sable" && python3 -m unittest discover -s tests; \
    else echo "RUN_TESTS=false : tests non exécutés dans l'image (CI, devpilot-verify.sh)"; fi \
    && python3 -m py_compile harness.py judge_protocol.py sandbox_server.py

# Étape 2 : exécution. Le serveur tourne sous l'utilisateur NON ROOT 1001 (propriétaire de la file partagée avec le
# backend) SANS aucune capacité (compose : cap_drop ALL, pas de cap_add) ; chaque exécution est un processus jetable
# du même utilisateur, borné par setrlimit + crochet d'audit + Landlock (story #156, sans privilège : file partagée
# inaccessible, CODE_SANDBOX_ISOLATION) ; système de fichiers en lecture seule, /tmp en tmpfs,
# aucun réseau joignable (réseau interne dont il est le seul membre).
FROM python:3.12-slim
# Dossier de la file partagée avec le backend (même propriétaire que l'utilisateur app du backend, uid 1001) : copié
# dans le volume nommé au premier montage.
RUN mkdir -p /var/lib/learnai-sandbox && chown 1001:1001 /var/lib/learnai-sandbox && chmod 700 /var/lib/learnai-sandbox
WORKDIR /app
COPY --from=build --chmod=644 /build/harness.py /build/judge_protocol.py /build/sandbox_server.py /app/
ENV CODE_SANDBOX_DIR=/var/lib/learnai-sandbox \
    CODE_SANDBOX_WORKERS=2 \
    CODE_SANDBOX_ISOLATION=auto \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1
# Santé : battement récent dans la file (le backend se sert du même battement).
HEALTHCHECK --interval=10s --timeout=5s --start-period=10s --retries=3 \
    CMD ["python3", "-I", "/app/sandbox_server.py", "--healthcheck"]
USER 1001:1001
ENTRYPOINT ["python3", "-I", "/app/sandbox_server.py"]
