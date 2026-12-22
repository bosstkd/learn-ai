# Proxy RESTREINT du socket Docker (story #248) : seul service qui monte /var/run/docker.sock (recette) ; ne relaie
# que create/start/wait/logs/delete des conteneurs learnai-run-<uuid> (voir proxy.py). Contexte = docker-proxy/.
# Étape 1 : tests (RUN_TESTS=true) ; un échec arrête la construction.
FROM python:3.12-slim AS build
ARG RUN_TESTS=false
WORKDIR /build
COPY proxy.py ./
COPY tests tests
RUN if [ "$RUN_TESTS" = "true" ]; then \
        echo "RUN_TESTS=true : tests du proxy" && python3 -m unittest discover -s tests; \
    else echo "RUN_TESTS=false : tests non exécutés dans l'image (CI, devpilot-verify.sh)"; fi \
    && python3 -m py_compile proxy.py

# Étape 2 : exécution. Utilisateur root SANS AUCUNE capacité (compose : cap_drop ALL) : il n'accède au socket qu'en
# tant que propriétaire du fichier (root:docker 660) ; système de fichiers en lecture seule.
FROM python:3.12-slim
WORKDIR /app
COPY --from=build --chmod=644 /build/proxy.py /app/proxy.py
ENV DOCKER_PROXY_LISTEN=0.0.0.0:2375 \
    DOCKER_PROXY_UPSTREAM=/var/run/docker.sock \
    DOCKER_PROXY_IMAGE=learnai-python-runner:1.7.0 \
    PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1
EXPOSE 2375
HEALTHCHECK --interval=10s --timeout=5s --start-period=5s --retries=3 \
    CMD ["python3", "-I", "/app/proxy.py", "--healthcheck"]
ENTRYPOINT ["python3", "-I", "/app/proxy.py"]
