#!/usr/bin/env python3
"""Outils RÉELS des tests de déploiement, sans Docker ni sudo : nginx (même version que l'image web), et pour le
test ACME pebble + pebble-challtestsrv (autorité ACME de test de Let's Encrypt) et certbot (même version que
l'image acme).

Usage : deploy-test-tools.py [--acme] [dossier de cache]   (défaut : <racine>/.cache/deploy-tools)
Affiche sur la sortie standard des lignes `export NOM=valeur` à évaluer par le shell :
  LEARNAI_NGINX_BIN, LEARNAI_NGINX_MIME (toujours) ;
  LEARNAI_PEBBLE_BIN, LEARNAI_CHALLTESTSRV_BIN, LEARNAI_CERTBOT_BIN (avec --acme).

Intégrité : paquets nginx (nginx.org) et archives pebble (GitHub) vérifiés par SHA-256 épinglé ; pip (roue
PyPI) par SHA-256 épinglé ; certbot et ses dépendances installés par ce pip en versions exactes (roues
binaires uniquement) dans le cache. Rien n'est installé dans le système.
"""
import hashlib
import io
import os
import subprocess
import sys
import tarfile
import urllib.request

NGINX_VERSION = "1.27.5"  # = image nginx:1.27-alpine (frontend/Dockerfile)
NGINX_DEB = (
    "https://nginx.org/packages/mainline/debian/pool/nginx/n/nginx/nginx_1.27.5-1~bookworm_amd64.deb",
    "dff9f251704744979a1e443c56a235cd0784a7f2caa617fd7f4996942c2cfbbe",
)
PEBBLE_VERSION = "v2.10.3"
PEBBLE = (
    f"https://github.com/letsencrypt/pebble/releases/download/{PEBBLE_VERSION}/pebble-linux-amd64.tar.gz",
    "7e33cf3e426b67e9e647c44e8cc91683caa8ab331f7a99e5e27fcee291c4c7e2",
    "pebble-linux-amd64/linux/amd64/pebble",
)
CHALLTESTSRV = (
    f"https://github.com/letsencrypt/pebble/releases/download/{PEBBLE_VERSION}/pebble-challtestsrv-linux-amd64.tar.gz",
    "00b2c5ef525cd8ad56cda898a7cac6169a10b0fd3f2a7456fe0cec92e7b36cb6",
    "pebble-challtestsrv-linux-amd64/linux/amd64/pebble-challtestsrv",
)
PIP_WHEEL = (
    "https://files.pythonhosted.org/packages/07/25/ee8c38ae72d66b844ce8eb9711ba905dba21ca1a8a0c960057c41cd23337/pip-26.3-py3-none-any.whl",
    "f3b60b20ffaadd4415ed7957212a38ac63fa4c5fa375bd0f4a797777940fad13",
)
CERTBOT_VERSION = "5.10.0"  # = image certbot/certbot:v5.10.0 (acme/Dockerfile)
CERTBOT_REQUIREMENTS = [
    f"certbot=={CERTBOT_VERSION}", f"acme=={CERTBOT_VERSION}", "certifi==2026.11.20", "cffi==2.1.1",
    "charset-normalizer==3.5.3", "configargparse==1.10.2", "configobj==5.0.9", "cryptography==51.0.0",
    "distro==1.9.0", "idna==3.20", "josepy==2.3.0", "parsedatetime==2.6", "pycparser==3.12",
    "pyopenssl==26.5.1", "pyrfc3339==2.1.2", "requests==2.34.2", "typing-extensions==4.16.0", "urllib3==2.8.0",
]


def log(message):
    print(f"deploy-test-tools: {message}", file=sys.stderr)


def download(url, sha256, target):
    if os.path.exists(target) and digest(target) == sha256:
        return target
    log(f"téléchargement de {url}")
    with urllib.request.urlopen(url, timeout=120) as response:
        data = response.read()
    actual = hashlib.sha256(data).hexdigest()
    if actual != sha256:
        sys.exit(f"deploy-test-tools: SHA-256 inattendu pour {url} : {actual}")
    with open(target + ".part", "wb") as out:
        out.write(data)
    os.replace(target + ".part", target)
    return target


def digest(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def deb_data(path):
    """Archive data.tar.* d'un paquet .deb (format ar), sans dpkg."""
    with open(path, "rb") as f:
        content = f.read()
    if not content.startswith(b"!<arch>\n"):
        sys.exit(f"deploy-test-tools: {path} n'est pas un paquet Debian")
    pos = 8
    while pos < len(content):
        header = content[pos:pos + 60]
        name = header[:16].decode().strip().rstrip("/")
        size = int(header[48:58].decode().strip())
        body = content[pos + 60:pos + 60 + size]
        if name.startswith("data.tar"):
            return tarfile.open(fileobj=io.BytesIO(body))
        pos += 60 + size + (size % 2)
    sys.exit(f"deploy-test-tools: data.tar absent de {path}")


def safe_extract(archive, root):
    """Extraction sans chemin absolu ni « .. » (filtre « tar » absent des Python < 3.11.4)."""
    for member in archive.getmembers():
        if member.name.startswith("/") or ".." in member.name.split("/"):
            sys.exit(f"deploy-test-tools: chemin refusé dans l'archive : {member.name}")
    if hasattr(tarfile, "tar_filter"):
        archive.extractall(root, filter="tar")
    else:
        archive.extractall(root)


def nginx(cache):
    root = os.path.join(cache, f"nginx-{NGINX_VERSION}")
    binary = os.path.join(root, "usr/sbin/nginx")
    if not os.path.exists(binary):
        deb = download(NGINX_DEB[0], NGINX_DEB[1], os.path.join(cache, os.path.basename(NGINX_DEB[0])))
        with deb_data(deb) as archive:
            safe_extract(archive, root)
    version = subprocess.run([binary, "-v"], capture_output=True, text=True)
    if version.returncode != 0 or NGINX_VERSION not in version.stderr:
        sys.exit(f"deploy-test-tools: nginx inutilisable : {version.stderr}")
    return {"LEARNAI_NGINX_BIN": binary, "LEARNAI_NGINX_MIME": os.path.join(root, "etc/nginx/mime.types")}


def from_tarball(cache, spec, name):
    url, sha256, member = spec
    binary = os.path.join(cache, f"{name}-{PEBBLE_VERSION}")
    if not os.path.exists(binary):
        archive = download(url, sha256, binary + ".tar.gz")
        with tarfile.open(archive) as tar:
            data = tar.extractfile(member).read()
        with open(binary + ".part", "wb") as out:
            out.write(data)
        os.chmod(binary + ".part", 0o755)
        os.replace(binary + ".part", binary)
    return binary


def certbot(cache):
    target = os.path.join(cache, f"certbot-{CERTBOT_VERSION}")
    wrapper = os.path.join(cache, f"certbot-{CERTBOT_VERSION}.sh")
    if not os.path.exists(os.path.join(target, "certbot", "__init__.py")):
        pip = download(PIP_WHEEL[0], PIP_WHEEL[1], os.path.join(cache, os.path.basename(PIP_WHEEL[0])))
        log(f"installation de certbot {CERTBOT_VERSION} dans {target}")
        subprocess.run([sys.executable, os.path.join(pip, "pip"), "install", "--quiet", "--disable-pip-version-check",
                        "--no-deps", "--only-binary=:all:", "--target", target, *CERTBOT_REQUIREMENTS], check=True)
    with open(wrapper, "w") as out:
        out.write(f'#!/bin/sh\nPYTHONPATH="{target}" exec "{sys.executable}" -c '
                  f'"import sys; from certbot.main import main; sys.exit(main())" "$@"\n')
    os.chmod(wrapper, 0o755)
    check = subprocess.run([wrapper, "--version"], capture_output=True, text=True)
    if check.returncode != 0 or CERTBOT_VERSION not in check.stdout + check.stderr:
        sys.exit(f"deploy-test-tools: certbot inutilisable : {check.stdout}{check.stderr}")
    return {"LEARNAI_CERTBOT_BIN": wrapper}


def main(argv):
    with_acme = "--acme" in argv
    rest = [a for a in argv if a != "--acme"]
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    cache = os.path.abspath(rest[0] if rest else os.path.join(root, ".cache", "deploy-tools"))
    os.makedirs(cache, exist_ok=True)
    env = nginx(cache)
    if with_acme:
        env["LEARNAI_PEBBLE_BIN"] = from_tarball(cache, PEBBLE, "pebble")
        env["LEARNAI_CHALLTESTSRV_BIN"] = from_tarball(cache, CHALLTESTSRV, "pebble-challtestsrv")
        env.update(certbot(cache))
    for name, value in env.items():
        print(f"export {name}='{value}'")


if __name__ == "__main__":
    main(sys.argv[1:])
