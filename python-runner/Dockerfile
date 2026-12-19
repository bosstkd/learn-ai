# Image d'exécution du code des apprenants (story #248) : learnai-python-runner:<python-runner/VERSION>.
# Un conteneur NEUF par exécution, créé par runner-service via le proxy du socket Docker (docker-proxy) avec : aucun
# réseau, système de fichiers en lecture seule, /tmp en tmpfs 64 Mo, utilisateur 65534, 64 processus, 256 Mo sans
# swap, 0,5 CPU ; supprimé à la fin. Bibliothèques figées : requirements.txt (versions exactes, sans dépendance libre).
# Story #302 : judge_protocol.py (COPIE IDENTIQUE de sandbox/judge_protocol.py) : tests exécutés hors de l'interpréteur
# du code de l'apprenant (processus juge).
# Story #251 : harnais de validation /opt/learnai/validate.py (tests cachés, jeton lu sur stdin), point d'entrée
# choisi par runner-service pour une validation (Entrypoint du conteneur, seule autre valeur admise par le proxy).
# Étape 1 : tests du point d'entrée (RUN_TESTS=true) ; un échec arrête la construction.
FROM python:3.12-slim AS build
ARG RUN_TESTS=false
WORKDIR /build
COPY run.py validate.py judge_protocol.py ./
COPY tests tests
RUN if [ "$RUN_TESTS" = "true" ]; then \
        echo "RUN_TESTS=true : tests du point d'entrée" && python3 -m unittest discover -s tests; \
    else echo "RUN_TESTS=false : tests non exécutés dans l'image (CI, devpilot-verify.sh)"; fi \
    && python3 -m py_compile run.py validate.py judge_protocol.py

# Étape 2 : image d'exécution.
FROM python:3.12-slim
ARG RUNNER_VERSION=1.5.0
LABEL org.opencontainers.image.title="learnai-python-runner" \
      org.opencontainers.image.version="${RUNNER_VERSION}"
COPY requirements.txt /opt/learnai/requirements.txt
RUN pip install --no-cache-dir --no-deps -r /opt/learnai/requirements.txt \
    && pip check \
    && python3 -c "import numpy, pandas, sklearn; print('numpy', numpy.__version__, 'pandas', pandas.__version__, 'scikit-learn', sklearn.__version__)"
COPY --from=build --chmod=644 /build/run.py /build/validate.py /build/judge_protocol.py /opt/learnai/
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    LEARNAI_RUNNER_VERSION=${RUNNER_VERSION}
WORKDIR /tmp
# Utilisateur non root « nobody » (65534), sans dossier personnel ni droit d'écriture hors /tmp.
USER 65534:65534
ENTRYPOINT ["python3", "-I", "-B", "/opt/learnai/run.py"]
CMD ["print('ok')"]
