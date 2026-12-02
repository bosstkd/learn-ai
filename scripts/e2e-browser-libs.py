#!/usr/bin/env python3
"""Bibliothèques système manquantes de Chromium (Playwright), sans sudo ni Docker (Debian uniquement).

Usage : e2e-browser-libs.py <navigateur> <dossier de cache>
Affiche sur la sortie standard le LD_LIBRARY_PATH à utiliser (vide si rien ne manque).

Comme pour libssl de mongod (scripts/real-mongo-tests.sh) : les paquets Debian de la version installée sont
téléchargés depuis deb.debian.org et extraits dans le cache (rien n'est installé dans le système). Intégrité :
InRelease vérifié par gpgv avec le trousseau Debian du système, puis SHA-256 de Packages.xz et de chaque .deb.
"""
import hashlib
import lzma
import os
import re
import subprocess
import sys
import urllib.request

MIRROR = os.environ.get("DEBIAN_MIRROR", "https://deb.debian.org/debian")
KEYRING = "/usr/share/keyrings/debian-archive-keyring.gpg"
ARCH = "amd64"
LIB_DIRS = ("usr/lib/x86_64-linux-gnu", "lib/x86_64-linux-gnu")

# Bibliothèque (soname) -> paquet Debian (headless shell de Chromium ; compléter si Playwright en exige d'autres).
PACKAGES = {
    "libatk-1.0.so.0": "libatk1.0-0",
    "libatk-bridge-2.0.so.0": "libatk-bridge2.0-0",
    "libatspi.so.0": "libatspi2.0-0",
    "libX11.so.6": "libx11-6",
    "libXcomposite.so.1": "libxcomposite1",
    "libXdamage.so.1": "libxdamage1",
    "libXext.so.6": "libxext6",
    "libXfixes.so.3": "libxfixes3",
    "libXrandr.so.2": "libxrandr2",
    "libXrender.so.1": "libxrender1",
    "libXi.so.6": "libxi6",
    "libgbm.so.1": "libgbm1",
    "libxkbcommon.so.0": "libxkbcommon0",
    "libnss3.so": "libnss3",
    "libnssutil3.so": "libnss3",
    "libsmime3.so": "libnss3",
    "libnspr4.so": "libnspr4",
    "libcups.so.2": "libcups2",
    "libdbus-1.so.3": "libdbus-1-3",
    "libdrm.so.2": "libdrm2",
    "libasound.so.2": "libasound2",
    "libxcb.so.1": "libxcb1",
    "libpango-1.0.so.0": "libpango-1.0-0",
    "libcairo.so.2": "libcairo2",
}


def log(message):
    print(f"e2e-browser-libs: {message}", file=sys.stderr)


def missing(binary, library_path):
    env = dict(os.environ, LD_LIBRARY_PATH=library_path)
    out = subprocess.run(["ldd", binary], capture_output=True, text=True, env=env).stdout
    return sorted({m.group(1) for m in re.finditer(r"^\s*(\S+) => not found", out, re.M)})


def fetch(url):
    with urllib.request.urlopen(url, timeout=60) as response:
        return response.read()


def installed(package):
    result = subprocess.run(["dpkg-query", "-W", "-f=${Status}", package], capture_output=True, text=True)
    return result.returncode == 0 and "install ok installed" in result.stdout


def packages_index(cache, codename):
    path = os.path.join(cache, f"Packages-{codename}")
    if os.path.exists(path):
        return open(path, encoding="utf-8").read()
    release = os.path.join(cache, f"InRelease-{codename}")
    with open(release, "wb") as f:
        f.write(fetch(f"{MIRROR}/dists/{codename}/InRelease"))
    subprocess.run(["gpgv", "--keyring", KEYRING, release], check=True, capture_output=True)
    name = f"main/binary-{ARCH}/Packages.xz"
    text = open(release, encoding="utf-8").read()
    sha = re.search(r"^ ([0-9a-f]{64})\s+\d+\s+" + re.escape(name) + "$", text.split("SHA256:")[1], re.M).group(1)
    data = fetch(f"{MIRROR}/dists/{codename}/{name}")
    if hashlib.sha256(data).hexdigest() != sha:
        raise SystemExit(f"invalid SHA-256 for {name}")
    content = lzma.decompress(data).decode("utf-8")
    with open(path, "w", encoding="utf-8") as f:
        f.write(content)
    return content


def parse(index):
    packages = {}
    for block in index.split("\n\n"):
        fields = dict(re.findall(r"^([A-Za-z0-9-]+): (.*)$", block, re.M))
        if "Package" in fields:
            packages.setdefault(fields["Package"], fields)
    return packages


def dependencies(fields):
    result = []
    for part in fields.get("Depends", "").split(","):
        first = part.split("|")[0].strip()
        if first:
            result.append(re.sub(r"[\s(:].*$", "", first))
    return result


def main():
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    binary, cache = sys.argv[1], os.path.abspath(sys.argv[2])
    root = os.path.join(cache, "root")
    library_path = ":".join(os.path.join(root, d) for d in LIB_DIRS)
    if not missing(binary, ""):
        return
    if not missing(binary, library_path):
        print(library_path)
        return
    os_release = open("/etc/os-release", encoding="utf-8").read()
    codename = re.search(r"^VERSION_CODENAME=(\w+)", os_release, re.M)
    if "ID=debian" not in os_release or not codename:
        raise SystemExit("only Debian is supported: install the Playwright dependencies (npx playwright install-deps)")
    os.makedirs(root, exist_ok=True)
    packages = parse(packages_index(cache, codename.group(1)))
    unknown = [lib for lib in missing(binary, library_path) if lib not in PACKAGES]
    if unknown:
        raise SystemExit(f"no Debian package known for {unknown}: add it to PACKAGES")
    todo = sorted({PACKAGES[lib] for lib in missing(binary, library_path)})
    done = set()
    while todo:
        name = todo.pop()
        if name in done or installed(name):
            continue
        done.add(name)
        fields = packages.get(name)
        if fields is None:
            raise SystemExit(f"package {name} not found in Debian {codename.group(1)}")
        deb = os.path.join(cache, os.path.basename(fields["Filename"]))
        if not os.path.exists(deb):
            log(f"download {fields['Filename']}")
            data = fetch(f"{MIRROR}/{fields['Filename']}")
            if hashlib.sha256(data).hexdigest() != fields["SHA256"]:
                raise SystemExit(f"invalid SHA-256 for {fields['Filename']}")
            with open(deb + ".part", "wb") as f:
                f.write(data)
            os.replace(deb + ".part", deb)
        subprocess.run(["dpkg-deb", "-x", deb, root], check=True)
        todo.extend(d for d in dependencies(fields) if d not in done)
    still = missing(binary, library_path)
    if still:
        raise SystemExit(f"still missing after extraction: {still}")
    print(library_path)


if __name__ == "__main__":
    main()
