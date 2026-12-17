#!/usr/bin/env python3
"""Bibliothèques système manquantes de Chromium (Playwright), sans sudo ni Docker (Debian et Ubuntu).

Usage : e2e-browser-libs.py <navigateur> <dossier de cache> [<table Playwright JSON>]
Affiche sur la sortie standard le LD_LIBRARY_PATH à utiliser (vide si rien ne manque).

Story #263 : e2e-browser-libs.py --emoji-font <dossier de cache>
Affiche le FONTCONFIG_FILE à utiliser pour qu'une police d'emoji EN COULEUR soit disponible (vide si le système en a
déjà une) : paquet « fonts-noto-color-emoji » de la distribution (même vérification gpgv + SHA-256) extrait dans le
cache, puis fichier fonts.conf qui reprend la configuration du système et ajoute ce dossier. Sans police d'emoji, un
emoji s'affiche en carré et e2e/tests/exercise-run.spec.mjs (rendu vérifié sur un canevas) échoue.

Aucune table n'est maintenue ici (story #88). Les paquets viennent, dans l'ordre :
  1. de la liste « chromium » du Playwright installé pour cette distribution (celle de « playwright install-deps »),
     lue par « node e2e/browser-deps.mjs <clé> » (ou fichier JSON en 3e argument / variable E2E_BROWSER_DEPS) ;
  2. pour une bibliothèque encore manquante : de la table « lib2package » de ce même Playwright ;
  3. à défaut : de l'index Contents de la distribution (quel paquet fournit usr/lib/<triplet>/<bibliothèque>),
     téléchargé une seule fois si besoin.
Comme pour libssl de mongod (scripts/real-mongo-tests.sh) : les paquets de la version installée sont téléchargés
depuis le miroir officiel et extraits dans le cache (rien n'est installé dans le système). Intégrité : InRelease
vérifié par gpgv avec le trousseau de la distribution, puis SHA-256 des index et de chaque .deb.
"""
import gzip
import hashlib
import json
import lzma
import os
import platform
import re
import subprocess
import sys
import urllib.request

# Distribution -> miroir, trousseau, composants. Ubuntu arm64 est sur ports.ubuntu.com.
DISTROS = {
    "debian": {
        "mirror": {"amd64": "https://deb.debian.org/debian", "arm64": "https://deb.debian.org/debian"},
        "keyring": "/usr/share/keyrings/debian-archive-keyring.gpg",
        "components": ["main"],
    },
    "ubuntu": {
        "mirror": {"amd64": "http://archive.ubuntu.com/ubuntu", "arm64": "http://ports.ubuntu.com/ubuntu-ports"},
        "keyring": "/usr/share/keyrings/ubuntu-archive-keyring.gpg",
        "components": ["main", "universe"],
    },
}
ARCHES = {"x86_64": ("amd64", "x64", "x86_64-linux-gnu"), "aarch64": ("arm64", "arm64", "aarch64-linux-gnu")}


def log(message):
    print(f"e2e-browser-libs: {message}", file=sys.stderr)


def fail(message):
    raise SystemExit(f"e2e-browser-libs: {message}")


def os_release(text):
    """(id, version_id, codename) de /etc/os-release."""
    fields = dict(re.findall(r'^([A-Z_]+)="?([^"\n]*)"?$', text, re.M))
    return fields.get("ID", ""), fields.get("VERSION_ID", ""), fields.get("VERSION_CODENAME", "")


def playwright_key(distro, version_id, machine):
    """Clé de la table de Playwright (« debian12-x64 », « ubuntu24.04-arm64 »)."""
    return f"{distro}{version_id}-{ARCHES[machine][1]}"


def missing(binary, library_path):
    env = dict(os.environ, LD_LIBRARY_PATH=library_path)
    out = subprocess.run(["ldd", binary], capture_output=True, text=True, env=env).stdout
    return sorted({m.group(1) for m in re.finditer(r"^\s*(\S+) => not found", out, re.M)})


def fetch(url):
    with urllib.request.urlopen(url, timeout=120) as response:
        return response.read()


def installed(package):
    result = subprocess.run(["dpkg-query", "-W", "-f=${Status}", package], capture_output=True, text=True)
    return result.returncode == 0 and "install ok installed" in result.stdout


class Archive:
    """Index signés d'une version de distribution (InRelease vérifié une fois, index mis en cache)."""

    def __init__(self, config, codename, arch, cache):
        self.config, self.codename, self.arch, self.cache = config, codename, arch, cache
        self.mirror = config["mirror"][arch]
        self._release = None

    def release(self):
        if self._release is None:
            path = os.path.join(self.cache, f"InRelease-{self.codename}")
            if not os.path.exists(path):
                with open(path + ".part", "wb") as f:
                    f.write(fetch(f"{self.mirror}/dists/{self.codename}/InRelease"))
                subprocess.run(["gpgv", "--keyring", self.config["keyring"], path + ".part"], check=True,
                               capture_output=True)
                os.replace(path + ".part", path)
            self._release = open(path, encoding="utf-8").read()
        return self._release

    def index(self, name):
        """Fichier d'index vérifié (SHA-256 de InRelease), décompressé et mis en cache."""
        path = os.path.join(self.cache, f"{self.codename}-{name.replace('/', '_')}")
        if os.path.exists(path):
            return path
        found = re.search(r"^ ([0-9a-f]{64})\s+\d+\s+" + re.escape(name) + "$",
                          self.release().split("SHA256:")[1], re.M)
        if not found:
            fail(f"{name} is not listed in InRelease of {self.codename}")
        log(f"download {name}")
        data = fetch(f"{self.mirror}/dists/{self.codename}/{name}")
        if hashlib.sha256(data).hexdigest() != found.group(1):
            fail(f"invalid SHA-256 for {name}")
        data = lzma.decompress(data) if name.endswith(".xz") else gzip.decompress(data)
        with open(path + ".part", "wb") as f:
            f.write(data)
        os.replace(path + ".part", path)
        return path

    def packages(self):
        packages = {}
        for component in self.config["components"]:
            text = open(self.index(f"{component}/binary-{self.arch}/Packages.xz"), encoding="utf-8").read()
            for name, fields in parse(text).items():
                packages.setdefault(name, fields)
        return packages

    def providers(self, libraries, lib_dir):
        """{bibliothèque: paquet} d'après l'index Contents (recherche de usr/lib/<triplet>/<bibliothèque>)."""
        wanted = {f"{lib_dir}/{lib}": lib for lib in libraries}
        wanted.update({f"{lib_dir.removeprefix('usr/')}/{lib}": lib for lib in libraries})
        found = {}
        # Debian : un index par composant ; Ubuntu (anciennes versions) : un seul, à la racine.
        names = [f"{c}/Contents-{self.arch}.gz" for c in self.config["components"]]
        names = [n for n in names if self.listed(n)] or [f"Contents-{self.arch}.gz"]
        for name in names:
            with open(self.index(name), encoding="utf-8", errors="replace") as f:
                found.update({k: v for k, v in contents_lookup(f, wanted).items() if k not in found})
        return found

    def listed(self, name):
        return re.search(r"\s" + re.escape(name) + "$", self.release(), re.M) is not None


def contents_lookup(lines, wanted):
    """Lignes « chemin   section/paquet[,section/paquet] » d'un index Contents -> {bibliothèque: paquet}."""
    found = {}
    for line in lines:
        path, _, owners = line.rstrip("\n").rpartition(" ")
        library = wanted.get(path.strip())
        if library and library not in found:
            found[library] = owners.split(",")[0].rsplit("/", 1)[-1]
    return found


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


def packages_for(libraries, table, lookup):
    """Paquets à extraire pour des bibliothèques manquantes : table de Playwright, sinon index Contents
    (``lookup`` : appelé seulement s'il en reste). Échec clair si une bibliothèque n'est fournie par aucun paquet."""
    by_table = {lib: table.get("lib2package", {}).get(lib) for lib in libraries}
    unknown = [lib for lib, package in by_table.items() if not package]
    if unknown:
        by_table.update(lookup(unknown))
    still = sorted(lib for lib, package in by_table.items() if not package)
    if still:
        fail(f"no package provides {still} (neither the Playwright table {table.get('key')} nor the Contents index)")
    return sorted(set(by_table.values()))


def extract(names, packages, cache, root, codename, follow=True, skip_installed=True):
    todo, done = sorted(set(names)), set()
    while todo:
        name = todo.pop()
        if name in done or (skip_installed and installed(name)):
            continue
        done.add(name)
        fields = packages.get(name)
        if fields is None:
            fail(f"package {name} not found in {codename}")
        deb = os.path.join(cache, os.path.basename(fields["Filename"]))
        if not os.path.exists(deb):
            log(f"download {fields['Filename']}")
            data = fetch(f"{fields['_mirror']}/{fields['Filename']}")
            if hashlib.sha256(data).hexdigest() != fields["SHA256"]:
                fail(f"invalid SHA-256 for {fields['Filename']}")
            with open(deb + ".part", "wb") as f:
                f.write(data)
            os.replace(deb + ".part", deb)
        subprocess.run(["dpkg-deb", "-x", deb, root], check=True)
        if follow:
            todo.extend(d for d in dependencies(fields) if d not in done)


EMOJI_PACKAGE = "fonts-noto-color-emoji"
EMOJI_PROBE = "1f389"  # 🎉, affiché par le scénario « Run »


def has_emoji_font(run=subprocess.run):
    """Vrai si fontconfig connaît une police d'emoji EN COULEUR qui contient 🎉 (fc-list ; absent => False)."""
    try:
        out = run(["fc-list", f":charset={EMOJI_PROBE}:color=true", "family"], capture_output=True,
                  text=True).stdout
    except OSError:
        return False
    return bool(out.strip())


def fonts_conf(font_dir, cache_dir, system_conf="/etc/fonts/fonts.conf"):
    """Contenu d'un fonts.conf qui reprend celui du système et ajoute le dossier de polices extrait. Pur."""
    def xml(text):
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return ('<?xml version="1.0"?>\n<!DOCTYPE fontconfig SYSTEM "fonts.dtd">\n<fontconfig>\n'
            f'  <include ignore_missing="yes">{xml(system_conf)}</include>\n'
            f'  <dir>{xml(font_dir)}</dir>\n'
            f'  <cachedir>{xml(cache_dir)}</cachedir>\n'
            '</fontconfig>\n')


def emoji_font(cache):
    """FONTCONFIG_FILE avec une police d'emoji en couleur ("" si le système en a déjà une)."""
    if has_emoji_font():
        return ""
    conf = os.path.join(cache, "fonts.conf")
    root = os.path.join(cache, "fonts-root")
    font_dir = os.path.join(root, "usr", "share", "fonts")
    if not os.path.isdir(font_dir):
        machine = platform.machine()
        if machine not in ARCHES:
            fail(f"unsupported architecture {machine}")
        distro, _, codename = os_release(open("/etc/os-release", encoding="utf-8").read())
        if distro not in DISTROS or not codename:
            fail(f"{distro or 'this system'} is not supported (Debian, Ubuntu): install {EMOJI_PACKAGE}")
        os.makedirs(cache, exist_ok=True)
        archive = Archive(DISTROS[distro], codename, ARCHES[machine][0], cache)
        packages = archive.packages()
        for fields in packages.values():
            fields["_mirror"] = archive.mirror
        os.makedirs(root, exist_ok=True)
        extract([EMOJI_PACKAGE], {EMOJI_PACKAGE: packages.get(EMOJI_PACKAGE)} if EMOJI_PACKAGE in packages else {},
                cache, root, codename, follow=False, skip_installed=False)
    with open(conf + ".part", "w", encoding="utf-8") as f:
        f.write(fonts_conf(font_dir, os.path.join(cache, "fontconfig-cache")))
    os.replace(conf + ".part", conf)
    return conf


BROWSER_DEPS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "e2e", "browser-deps.mjs")


def load_table(path, key):
    """Table du fichier donné, sinon celle du Playwright installé (node e2e/browser-deps.mjs <clé>)."""
    if path:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    result = subprocess.run([os.environ.get("NODE", "node"), BROWSER_DEPS, key], capture_output=True, text=True)
    if result.returncode != 0:
        fail(f"the installed Playwright has no dependency table for {key} ({result.stderr.strip()}): "
             "install the Playwright dependencies (sudo npx playwright install-deps chromium)")
    return json.loads(result.stdout)


def main():
    if len(sys.argv) == 3 and sys.argv[1] == "--emoji-font":
        print(emoji_font(os.path.abspath(sys.argv[2])))
        return
    if len(sys.argv) not in (3, 4):
        raise SystemExit(__doc__)
    binary, cache = sys.argv[1], os.path.abspath(sys.argv[2])
    table_path = sys.argv[3] if len(sys.argv) == 4 else os.environ.get("E2E_BROWSER_DEPS")
    machine = platform.machine()
    if machine not in ARCHES:
        fail(f"unsupported architecture {machine}")
    arch, _, triplet = ARCHES[machine]
    lib_dirs = (f"usr/lib/{triplet}", f"lib/{triplet}")
    root = os.path.join(cache, "root")
    library_path = ":".join(os.path.join(root, d) for d in lib_dirs)
    if not missing(binary, ""):
        return
    if not missing(binary, library_path):
        print(library_path)
        return
    distro, version_id, codename = os_release(open("/etc/os-release", encoding="utf-8").read())
    if distro not in DISTROS or not codename:
        fail(f"{distro or 'this system'} is not supported (Debian, Ubuntu): "
             "install the Playwright dependencies (sudo npx playwright install-deps chromium)")
    table = load_table(table_path, playwright_key(distro, version_id, machine))
    os.makedirs(root, exist_ok=True)
    archive = Archive(DISTROS[distro], codename, arch, cache)
    packages = archive.packages()
    for fields in packages.values():
        fields["_mirror"] = archive.mirror
    # 1. Liste officielle de Playwright (avec dépendances), puis 2./3. ce qui manque encore.
    extract(table.get("packages", []), packages, cache, root, codename)
    remaining = missing(binary, library_path)
    if remaining:
        extract(packages_for(remaining, table, lambda libs: archive.providers(libs, lib_dirs[0])),
                packages, cache, root, codename)
    still = missing(binary, library_path)
    if still:
        fail(f"still missing after extraction: {still}")
    print(library_path)


if __name__ == "__main__":
    main()
