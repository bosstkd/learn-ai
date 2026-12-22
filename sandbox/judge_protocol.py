"""Protocole entre le processus APPRENANT et le processus JUGE (stories #281 et #302).

COPIE IDENTIQUE dans sandbox/judge_protocol.py (bac à sable, harness.py) et python-runner/judge_protocol.py (moteur
Docker, validate.py) : chaque image a son propre contexte de construction ; deploy-tests/python-runner.test.mjs exige
que les deux fichiers soient identiques octet pour octet.

Le processus APPRENANT exécute le code de l'apprenant et ne reçoit jamais les tests ; le processus JUGE exécute les
tests et ne charge jamais le code de l'apprenant. Entre les deux, des lignes JSON sur deux tubes :

- valeurs SIMPLES (None, booléens, nombres, chaînes, octets, listes, tuples, ensembles, dictionnaires de ces valeurs,
  de types EXACTS) passées PAR VALEUR : elles deviennent de vrais objets du juge ; tout autre objet reste chez
  l'apprenant et le juge n'en tient qu'une RÉFÉRENCE (`Remote`, tag "r") dont chaque opération est un appel au
  processus apprenant ; une référence n'est jamais égale (ni ordonnée) par rapport à une valeur simple ;
- story #302, GLOBALES EN DIRECT : la portée d'un test (`LiveScope`) relit chez l'apprenant un nom global de son code
  dès que du code de l'apprenant a pu tourner depuis la dernière lecture (compteur `epoch` du lien), et cherche chez
  lui un nom inconnu du test (global créé par une fonction de l'apprenant) ; un nom affecté par le test lui appartient ;
- story #302, FONCTIONS DU TEST : une fonction (lambda, fonction, méthode liée, fonction native hors liste interdite,
  type simple) passée par un test au code de l'apprenant devient chez lui un `JudgeProxy` (tag "j") : l'appeler
  exécute la fonction DANS LE JUGE (rappel imbriqué, profondeur bornée) ; une assertion qui échoue dans un rappel
  fait échouer le test même si le code de l'apprenant l'attrape ;
- story #302, EXCEPTIONS DE L'APPRENANT : une classe d'exception du code de l'apprenant (tag "x") devient chez le
  juge une classe MIROIR de même nom, dérivée du miroir de sa classe parente de l'apprenant puis de la classe native
  la plus proche : `except InsufficientFunds`, `type(e).__name__`, `isinstance(e, ValueError)` et les attributs de
  l'exception (relus chez l'apprenant) gardent leur sens ; ses arguments simples passent par valeur ;
- story #325, OBJETS DU TEST : une instance d'une classe définie par un test, cette classe elle-même, ou un itérateur
  du juge (générateur, itérateur natif) passés au code de l'apprenant deviennent chez lui un `JudgeObject` (tag "o") :
  chaque opération (attribut PUBLIC, appel, opérateurs, itération...) s'exécute DANS LE JUGE (`JudgeLink.object_op` ;
  jamais un attribut commençant par « _ », jamais un module ni une classe quelconque) ; rendu au juge, c'est le même
  objet (identité conservée) ;
- story #325, TABLEAUX NUMÉRIQUES : un tableau numpy (ou un scalaire numpy) de booléens, entiers ou flottants passe
  PAR VALEUR (tag "a" : type, forme, valeurs) et devient un vrai tableau du numpy DU JUGE (`arrays`) : les outils de
  comparaison des tests (numpy.array_equal...) ne sont jamais ceux, modifiables, de l'apprenant ; sans numpy chez le
  juge, il reste une référence ;
- story #327, TABLES pandas : une DataFrame ou une Series dont les valeurs, l'index et les noms sont simples
  (colonnes de booléens/entiers/flottants, ou colonnes « object » de valeurs simples) passe PAR VALEUR (tag "p" :
  nature, index, colonnes) et devient une vraie table du pandas DU JUGE (`frames`) : pandas.testing,
  DataFrame.equals... comparent alors des données, sans aller-retour vers l'apprenant ; sans pandas chez le juge, ou
  table d'un autre type, elle reste une référence ; dans l'autre sens, une table d'un test devient chez l'apprenant
  une table de SON pandas (dictionnaire de listes / liste sans pandas) ; story #339 : colonnes et index de DATES ou
  de DURÉES sans fuseau (datetime64/timedelta64 numpy, transmis en entiers int64, NaT compris) et colonnes de
  CATÉGORIES (codes + catégories simples + ordonné) passent aussi par valeur ;
- story #325, SORTIE AU FIL DE L'EAU : la sortie affichée par l'apprenant est transmise au juge dès qu'elle est écrite
  (message ["out", texte, tronqué], `LearnerLink.output`, cumulée par `Channel.output_text`) : un apprenant relancé
  après un délai ne fait plus perdre la sortie des précédents.

Les messages du processus apprenant ne sont jamais crus : chaque valeur est relue strictement (`from_wire`), une
ligne illisible est ignorée, une rupture (tube fermé, ligne trop longue) => `LearnerGone`.
"""

import json
import os
import sys
import types

MAX_WIRE_DEPTH = 32
MAX_WIRE_ITEMS = 100000
MAX_INT_DIGITS = 4300
MAX_REFERENCES = 100000
MAX_RPC_LINE = 8 * 1024 * 1024
MAX_NESTING = 64
MAX_MESSAGE = 500
MAX_CLASS_CHAIN = 32
MAX_CLASS_NAME = 100
MAX_SKIPPED_LINES = 1000
WIRE_COLLECTIONS = {"l": list, "t": tuple, "S": set, "F": frozenset}
# Fonctions natives jamais exécutées pour le compte du code de l'apprenant (elles lui donneraient la main sur le juge).
DENIED_CALLBACKS = frozenset((
    "exec", "eval", "compile", "__import__", "open", "breakpoint", "input", "getattr", "setattr", "delattr",
    "globals", "locals", "vars", "dir", "help", "exit", "quit", "__build_class__", "memoryview", "id", "print",
    "type", "object", "super", "classmethod", "staticmethod", "property",
))
SAFE_CALLBACK_TYPES = (int, float, str, bool, bytes, list, tuple, dict, set, frozenset)
# Story #325 : nom du module des portées de test (classes définies par un test : `__module__` == TEST_MODULE).
TEST_MODULE = "__test__"
MAX_OUTPUT_CHARS = 4000
ARRAY_KINDS = frozenset("biuf")
MAX_ARRAY_DIMENSIONS = 32


class WireError(ValueError):
    """Valeur du protocole mal formée (jamais produite par le protocole lui-même)."""


class LearnerGone(BaseException):
    """Le processus apprenant s'est arrêté ou a rompu le protocole : la correction s'arrête là (BaseException : un
    `except Exception` d'un test ne l'avale pas)."""


class JudgeGone(BaseException):
    """Côté APPRENANT : le juge a fermé le tube pendant un rappel (fin de la correction)."""


# --- Valeurs -----------------------------------------------------------------------------------------------------

def to_wire(value, reference, budget=None, depth=0, type_=type, list_=list, tuple_=tuple, set_=set,
            frozenset_=frozenset, dict_=dict, int_repr=int.__repr__, float_repr=float.__repr__, hex_=bytes.hex,
            items_=dict.items, iterate=iter):
    """Valeur -> forme du protocole. Types EXACTS seulement ; tout autre objet => `reference(value)` (qui renvoie une
    forme ["r"|"j"|"x"|"m", …] ou lève). Pur (hors `reference`)."""
    budget = budget if budget is not None else [MAX_WIRE_ITEMS]
    budget[0] -= 1
    if budget[0] < 0:
        raise OverflowError("This value is too large to be passed between the code and the tests.")
    kind = type_(value)
    if value is None:
        return ["n"]
    if kind is bool:
        return ["b", value is True]
    if kind is int:
        try:
            return ["i", int_repr(value)]
        except ValueError:  # trop de chiffres pour une conversion en texte
            return reference(value)
    if kind is float:
        return ["f", float_repr(value)]
    if kind is str:
        return ["s", value]
    if kind is bytes:
        return ["y", hex_(value)]
    if depth < MAX_WIRE_DEPTH:
        for tag, collection in (("l", list_), ("t", tuple_), ("S", set_), ("F", frozenset_)):
            if kind is collection:
                return [tag, [to_wire(item, reference, budget, depth + 1) for item in iterate(value)]]
        if kind is dict_:
            return ["d", [[to_wire(key, reference, budget, depth + 1), to_wire(item, reference, budget, depth + 1)]
                          for key, item in items_(value)]]
    return reference(value)


def _digits(text):
    body = text[1:] if text[:1] == "-" else text
    return 0 < len(body) <= MAX_INT_DIGITS and body.isascii() and body.isdigit()


SPECIAL_TAGS = ("j", "x", "m", "o", "a", "p")
FRAME_KINDS = ("frame", "series")
OBJECT_DTYPE = "O"
CATEGORY_DTYPE = "category"
TIME_UNITS = frozenset(("ns", "us", "ms", "s", "m", "h", "D", "W", "M", "Y"))
NAT = -(2 ** 63)  # valeur entière de NaT (date ou durée absente) dans numpy
MAX_ZONE_LENGTH = 64
_ZONE_CHARACTERS = frozenset("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_+-/:")
# Story #351 : colonnes « nullables » de pandas (valeur absente = pd.NA) transmises PAR VALEUR, absente = None :
# {type pandas: (type Python des valeurs, bornes entières (min, max) ou None)}.
NULLABLE_DTYPES = {
    **{"Int%d" % bits: (int, (-(2 ** (bits - 1)), 2 ** (bits - 1) - 1)) for bits in (8, 16, 32, 64)},
    **{"UInt%d" % bits: (int, (0, 2 ** bits - 1)) for bits in (8, 16, 32, 64)},
    "Float32": (float, None), "Float64": (float, None), "boolean": (bool, None),
}


def valid_zone(text):
    """Story #351 (pur) : nom de fuseau horaire transmis avec des dates ("UTC", "Europe/Paris", "Etc/GMT+1"...) :
    1..MAX_ZONE_LENGTH caractères de _ZONE_CHARACTERS, jamais un chemin (ni "/" initial, ni "..")."""
    return type(text) is str and 0 < len(text) <= MAX_ZONE_LENGTH and set(text) <= _ZONE_CHARACTERS \
        and not text.startswith("/") and ".." not in text


def valid_dtype(text):
    """Type d'un tableau transmis : booléens, entiers ou flottants d'au plus 16 octets ("<i8", "|b1"...). Pur."""
    if type(text) is not str or not 2 <= len(text) <= 4:
        return False
    body = text[1:] if text[0] in "<>|=" else text
    return len(body) >= 2 and body[0] in ARRAY_KINDS and body[1:].isdigit() and 0 < int(body[1:]) <= 16


def valid_time_dtype(text):
    """Story #339 (pur) : type numpy de dates ou de durées SANS fuseau, petit-boutiste ou natif ("<M8[ns]",
    "<m8[s]"...). Leurs valeurs sont transmises en entiers int64 (NaT = NAT)."""
    if type(text) is not str or not 6 <= len(text) <= 8 or text[0] not in "<=" or text[1] not in "Mm" \
            or text[2:4] != "8[" or text[-1] != "]":
        return False
    return text[4:-1] in TIME_UNITS


def array_parts(body):
    """Story #325 (pur) : corps d'un tag "a" [type, forme|None, valeurs, référence] contrôlé -> (type, forme,
    valeurs, référence) ; forme None = scalaire (une valeur). Toute forme inattendue => WireError."""
    if type(body) is not list or len(body) != 4:
        raise WireError("malformed array")
    dtype, shape, values, ref = body
    if not valid_dtype(dtype) or type(values) is not list or type(ref) is not int \
            or not 0 <= ref < MAX_REFERENCES:
        raise WireError("malformed array")
    if shape is None:
        size = 1
    else:
        if type(shape) is not list or len(shape) > MAX_ARRAY_DIMENSIONS \
                or any(type(n) is not int or not 0 <= n <= MAX_WIRE_ITEMS for n in shape):
            raise WireError("malformed array")
        size = 1
        for n in shape:
            size *= n
    if size != len(values) or size > MAX_WIRE_ITEMS:
        raise WireError("malformed array")
    return dtype, shape, values, ref


def array_values(values):
    """Valeurs d'un tableau transmis (formes "b", "i", "f" seulement) -> liste de VRAIS bool/int/float. Pur."""
    plain = []
    for item in values:
        value = from_wire(item, _no_reference)
        if type(value) not in (bool, int, float):
            raise WireError("malformed array")
        plain.append(value)
    return plain


def _no_reference(number):
    raise WireError("unexpected reference")


def nested(values, shape):
    """Valeurs à plat -> listes imbriquées de la forme donnée (scalaire si forme None). Pur."""
    if shape is None:
        return values[0]
    if not shape:
        return values[0]
    if len(shape) == 1:
        return list(values)
    step = len(values) // shape[0] if shape[0] else 0
    return [nested(values[i * step:(i + 1) * step], shape[1:]) for i in range(shape[0])]


def numpy_array(dtype, shape, values, modules=None):
    """Tableau du numpy DÉJÀ CHARGÉ par ce processus (jamais importé ici) ; listes imbriquées sans numpy."""
    numpy = (modules if modules is not None else sys.modules).get("numpy")
    if numpy is None:
        return nested(values, shape)
    data = numpy.array(values, dtype=numpy.dtype(dtype))
    return data.reshape(shape) if shape is not None else data[0]


def _plain(wire, allowed):
    """Valeur transmise SIMPLE d'un type permis (`allowed`) ; sinon WireError. Pur."""
    value = from_wire(wire, _no_reference)
    if type(value) not in allowed:
        raise WireError("malformed table")
    return value


_LABEL_TYPES = (type(None), bool, int, float, str, tuple)
_CELL_TYPES = {OBJECT_DTYPE: (type(None), bool, int, float, str)}


def _label(wire):
    """Nom de colonne / valeur d'index : valeur simple HACHABLE (n-uplets de valeurs simples compris). Pur."""
    value = _plain(wire, _LABEL_TYPES)
    try:
        hash(value)
    except TypeError:
        raise WireError("malformed table") from None
    return value


def _time_values(values):
    """Story #339 : valeurs int64 d'une colonne/d'un index de dates ou de durées (NaT compris). Pur."""
    plain = [_plain(item, (int,)) for item in values]
    if any(not NAT <= value < 2 ** 63 for value in plain):
        raise WireError("malformed table")
    return plain


def _category_parts(extra):
    """Story #339 : [catégories, ordonné] d'une colonne de catégories -> (catégories, ordonné) ; catégories simples,
    distinctes, jamais None. Pur."""
    if type(extra) is not list or len(extra) != 2 or type(extra[0]) is not list or type(extra[1]) is not bool:
        raise WireError("malformed table")
    categories = [_label(item) for item in extra[0]]
    if any(item is None or type(item) is tuple for item in categories) or len(set(categories)) != len(categories):
        raise WireError("malformed table")
    return categories, extra[1]


def frame_parts(body):
    """Story #327 (pur) : corps d'un tag "p" [nature, index, colonnes, référence] contrôlé -> (nature, index,
    colonnes, référence) en VRAIES valeurs : nature "frame"|"series" ; index None (index par défaut 0..n-1) ou
    (nom, [valeurs]) ; colonnes [(nom, type, [valeurs])] (une seule pour une Series), type = type numpy simple
    ("<i8"...) ou "O" (valeurs simples). Longueurs égales, au plus MAX_WIRE_ITEMS valeurs. Sinon WireError.

    Story #339 : index de dates/durées = [nom, [entiers int64], type] -> (nom, [entiers], type) ; colonne de
    dates/durées = type `valid_time_dtype`, valeurs entières int64 ; colonne de catégories = [nom, "category",
    [codes -1..n-1], [[catégories], ordonné]] -> (nom, "category", [codes], ([catégories], ordonné))."""
    if type(body) is not list or len(body) != 4:
        raise WireError("malformed table")
    kind, index, columns, ref = body
    if kind not in FRAME_KINDS or type(columns) is not list or type(ref) is not int \
            or not 0 <= ref < MAX_REFERENCES or (kind == "series" and len(columns) != 1):
        raise WireError("malformed table")
    total = 0
    if index is not None:
        if type(index) is not list or len(index) not in (2, 3, 4) or type(index[1]) is not list:
            raise WireError("malformed table")
        total += len(index[1])
        if total > MAX_WIRE_ITEMS:
            raise WireError("malformed table")
        if len(index) == 4:  # story #351 : index de dates AVEC fuseau
            if not valid_time_dtype(index[2]) or index[2][1] != "M" or not valid_zone(index[3]):
                raise WireError("malformed table")
            index = (_label(index[0]), _time_values(index[1]), index[2], index[3])
        elif len(index) == 3:
            if not valid_time_dtype(index[2]):
                raise WireError("malformed table")
            index = (_label(index[0]), _time_values(index[1]), index[2])
        else:
            index = (_label(index[0]), [_label(item) for item in index[1]])
    plain_columns, length = [], None
    for column in columns:
        if type(column) is not list or len(column) not in (3, 4) or type(column[2]) is not list:
            raise WireError("malformed table")
        name, dtype, values = column[:3]
        zoned = len(column) == 4 and valid_time_dtype(dtype)  # story #351 : dates avec fuseau
        if (len(column) == 4) != (dtype == CATEGORY_DTYPE or zoned) \
                or (zoned and (dtype[1] != "M" or not valid_zone(column[3]))):
            raise WireError("malformed table")
        if dtype not in (OBJECT_DTYPE, CATEGORY_DTYPE) and dtype not in NULLABLE_DTYPES and not valid_dtype(dtype) \
                and not valid_time_dtype(dtype):
            raise WireError("malformed table")
        total += len(values) + 1
        if total > MAX_WIRE_ITEMS or (length is not None and len(values) != length):
            raise WireError("malformed table")
        length = len(values)
        if dtype == CATEGORY_DTYPE:
            categories, ordered = _category_parts(column[3])
            total += len(categories)
            if total > MAX_WIRE_ITEMS:
                raise WireError("malformed table")
            codes = [_plain(item, (int,)) for item in values]
            if any(not -1 <= code < len(categories) for code in codes):
                raise WireError("malformed table")
            plain_columns.append((_label(name), dtype, codes, (categories, ordered)))
        elif zoned:
            plain_columns.append((_label(name), dtype, _time_values(values), column[3]))
        elif valid_time_dtype(dtype):
            plain_columns.append((_label(name), dtype, _time_values(values)))
        elif dtype in NULLABLE_DTYPES:
            plain_columns.append((_label(name), dtype, _nullable_values(dtype, values)))
        else:
            allowed = _CELL_TYPES.get(dtype, (bool, int, float))
            plain_columns.append((_label(name), dtype, [_plain(item, allowed) for item in values]))
    if index is not None and length is not None and len(index[1]) != length:
        raise WireError("malformed table")
    return kind, index, plain_columns, ref


def _nullable_values(dtype, values):
    """Story #351 : valeurs d'une colonne nullable (None = absente) du type annoncé, entiers dans leurs bornes. Pur."""
    kind, bounds = NULLABLE_DTYPES[dtype]
    allowed = (type(None), kind, int) if kind is float else (type(None), kind)
    plain = [_plain(item, allowed) for item in values]
    if bounds is not None and any(value is not None and not bounds[0] <= value <= bounds[1] for value in plain):
        raise WireError("malformed table")
    return plain


def plain_column(column):
    """Story #339 (pur) : valeurs d'une colonne de `frame_parts` sans pandas : catégories décodées (None si absente),
    dates/durées en entiers int64 (NAT si absente ; story #351 : instants UTC pour des dates avec fuseau), colonnes
    nullables avec None pour une valeur absente, autres valeurs telles quelles."""
    if column[1] == CATEGORY_DTYPE:
        categories = column[3][0]
        return [None if code < 0 else categories[code] for code in column[2]]
    return list(column[2])


def pandas_object(kind, index, columns, modules=None):
    """Story #327 : table du pandas DÉJÀ CHARGÉ par ce processus (jamais importé ici) d'après `frame_parts` ; sans
    pandas : liste (Series) ou dictionnaire {colonne: liste} (DataFrame), voir `plain_column`."""
    modules = modules if modules is not None else sys.modules
    pandas, numpy = modules.get("pandas"), modules.get("numpy")
    if pandas is None or numpy is None:
        if kind == "series":
            return plain_column(columns[0])
        return {column[0]: plain_column(column) for column in columns}

    def times(values, dtype):
        return numpy.array(values, dtype="<i8").view(dtype)

    def zoned(values, dtype, zone, name=None):  # story #351 : instants UTC puis fuseau d'origine
        return pandas.DatetimeIndex(times(values, dtype), name=name).tz_localize("UTC").tz_convert(zone)
    if index is None:
        labels = None
    elif len(index) == 4:
        labels = zoned(index[1], index[2], index[3], index[0])
    elif len(index) == 3:
        labels = pandas.Index(times(index[1], index[2]), name=index[0])
    else:
        labels = pandas.Index(index[1], name=index[0])

    def series(name, column):
        dtype, values = column[1], column[2]
        if dtype == CATEGORY_DTYPE:
            categories, ordered = column[3]
            data = pandas.Categorical.from_codes(values, categories=categories, ordered=ordered)
            return pandas.Series(data, name=name, index=labels)
        if valid_time_dtype(dtype) and len(column) == 4:
            return pandas.Series(zoned(values, dtype, column[3]), name=name, index=labels)
        if valid_time_dtype(dtype):
            return pandas.Series(times(values, dtype), name=name, index=labels)
        if dtype in NULLABLE_DTYPES:  # story #351 : None => pd.NA du type nullable
            return pandas.Series(values, dtype=dtype, name=name, index=labels)
        kind_of = object if dtype == OBJECT_DTYPE else numpy.dtype(dtype)
        return pandas.Series(values, dtype=kind_of, name=name, index=labels)
    if kind == "series":
        return series(columns[0][0], columns[0])
    frame = pandas.DataFrame({position: series(None, column) for position, column in enumerate(columns)},
                             index=labels)
    frame.columns = pandas.Index([column[0] for column in columns])
    return frame


def from_wire(value, resolve, depth=0, special=None):
    """Forme du protocole -> VRAIS objets de ce processus ; ["r", n] => `resolve(n)` ; tags "j", "x", "m", "o", "a" =>
    `special(tag, corps)` (absent : refusés). Toute forme inattendue => WireError. Pur (hors `resolve`/`special`)."""
    if type(value) is not list or not value or type(value[0]) is not str or depth > MAX_WIRE_DEPTH + 1:
        raise WireError("malformed value")
    tag, size = value[0], len(value)
    if tag == "n" and size == 1:
        return None
    if size != 2:
        raise WireError("malformed value")
    body = value[1]
    if tag == "b" and type(body) is bool:
        return body
    if tag == "i" and type(body) is str and _digits(body):
        return int(body)
    if tag == "f" and type(body) is str and len(body) <= 64:
        try:
            return float(body)
        except ValueError:
            raise WireError("malformed float") from None
    if tag == "s" and type(body) is str:
        return body
    if tag == "y" and type(body) is str:
        try:
            return bytes.fromhex(body)
        except ValueError:
            raise WireError("malformed bytes") from None
    if tag in WIRE_COLLECTIONS and type(body) is list:
        return WIRE_COLLECTIONS[tag](from_wire(item, resolve, depth + 1, special) for item in body)
    if tag == "d" and type(body) is list:
        result = {}
        for pair in body:
            if type(pair) is not list or len(pair) != 2:
                raise WireError("malformed dict")
            result[from_wire(pair[0], resolve, depth + 1, special)] = from_wire(pair[1], resolve, depth + 1, special)
        return result
    if tag == "r" and type(body) is int and 0 <= body < MAX_REFERENCES:
        return resolve(body)
    if tag in SPECIAL_TAGS and special is not None:
        return special(tag, body)
    raise WireError("malformed value")


# --- Tubes -------------------------------------------------------------------------------------------------------

class LineReader:
    """Lignes d'un descripteur (tube) ; None à la fin du tube ou au-delà de `limit` octets sans fin de ligne."""

    def __init__(self, fd, limit=MAX_RPC_LINE, read=os.read):
        self.fd, self.limit, self.read, self.buffer = fd, limit, read, b""

    def line(self):
        while b"\n" not in self.buffer:
            if len(self.buffer) > self.limit:
                return None
            block = self.read(self.fd, 65536)
            if not block:
                return None
            self.buffer += block
        line, _, self.buffer = self.buffer.partition(b"\n")
        return line.decode("utf-8", errors="replace")


def write_all(fd, data, write=os.write):
    view = memoryview(data)
    while view:
        view = view[write(fd, view):]


def parse_message(line, loads=json.loads):
    """Message du protocole d'une ligne (liste JSON commençant par une chaîne), None sinon. Pur."""
    if not line:
        return None
    try:
        message = loads(line)
    except (ValueError, RecursionError):
        return None
    if type(message) is not list or not message or type(message[0]) is not str:
        return None
    return message


# --- Exceptions --------------------------------------------------------------------------------------------------

def class_name(cls, type_name=type.__dict__["__name__"].__get__):
    """Nom d'une classe lu par le descripteur NATIF ("" sinon). Pur."""
    try:
        name = type_name(cls)
    except TypeError:
        return ""
    return name if type(name) is str else ""


def error_args(error, args_of=BaseException.__dict__["args"].__get__):
    return args_of(error)


def _text(value, limit=MAX_MESSAGE):
    if type(value) is not str:
        return ""
    text = str.__getitem__(value, slice(0, limit))
    return text if type(text) is str else ""


def exception_message(error, args_of=error_args, type_=type, str_=str):
    """Message d'une exception lu par le descripteur NATIF de ses arguments (aucun code de l'apprenant). Pur."""
    args = args_of(error)
    if len(args) == 1:
        if type_(args[0]) is str_:
            return _text(args[0])
        if type_(args[0]) in (int, float, bool):
            return repr(args[0])
    return ""


def builtin_exception_name(error, builtins_dict, mro_of=type.__dict__["__mro__"].__get__, type_=type):
    """Nom de la plus proche classe d'exception NATIVE de `error` (une classe de l'apprenant dérivée de ValueError
    devient ValueError). Pur."""
    for cls in mro_of(type_(error)):
        name = class_name(cls)
        if builtins_dict.get(name) is cls:
            return name
    return "Exception"


def native_exception_class(name, builtins_dict):
    """Classe d'exception NATIVE d'après son nom (Exception sinon ; jamais LearnerGone). Pur."""
    cls = builtins_dict.get(name) if type(name) is str else None
    if not (isinstance(cls, type) and issubclass(cls, BaseException)) or issubclass(cls, (LearnerGone, JudgeGone)):
        return Exception
    return cls


def exception_from(name, message, builtins_dict):
    """Exception reconstruite d'après le nom envoyé par l'autre processus : classe NATIVE seulement (sinon
    Exception), construite avec le message (ou sans, ou une classe parente si son constructeur l'exige). Pur."""
    cls = native_exception_class(name, builtins_dict)
    message = message if type(message) is str else ""
    for candidate in cls.__mro__:
        if not (isinstance(candidate, type) and issubclass(candidate, BaseException)):
            continue
        try:
            return candidate(message) if message else candidate()
        except Exception:  # noqa: BLE001 : constructeur à plusieurs arguments (UnicodeDecodeError...)
            continue
    return Exception(message)


def valid_class_name(name):
    return type(name) is str and 0 < len(name) <= MAX_CLASS_NAME and name.isidentifier()


def exception_chain(cls, builtins_dict, number, mro_of=type.__dict__["__mro__"].__get__):
    """Côté APPRENANT : ([[référence, nom], …] des classes d'exception de l'apprenant de la plus dérivée à la plus
    générale, nom de la classe native la plus proche). `number(classe)` = numéro de référence. Pur (hors number)."""
    chain = []
    for candidate in mro_of(cls):
        name = class_name(candidate)
        if builtins_dict.get(name) is candidate:
            return chain, name
        if not issubclass(candidate, BaseException):
            continue  # classe de mélange (mixin) : ignorée
        if len(chain) < MAX_CLASS_CHAIN:
            chain.append([number(candidate), name if valid_class_name(name) else "LearnerError"])
    return chain, "Exception"


# --- Côté JUGE ---------------------------------------------------------------------------------------------------

_link = None  # lien du juge (posé par `JudgeLink.install`)


def _remote_call(op, name, values, kwargs=None):
    if _link is None:
        raise LearnerGone("no learner process")
    return _link.call(op, name, values, kwargs)


def _ref(remote):
    return object.__getattribute__(remote, "_learnai_ref")


def _checked(value, kind, what):
    if type(value) is not kind:
        raise TypeError(f"{what} should return {kind.__name__}, not an object of your code")
    return value


def _compare(name):
    def method(self, other):
        if type(other) is not Remote:
            return NotImplemented  # un objet de l'apprenant n'est jamais égal à une valeur simple du test
        return _remote_call("binary", name, [self, other])
    method.__name__ = f"__{name}__"
    return method


def _forward(name, reflected=False):
    def method(self, other):
        return _remote_call("binary", name, [other, self] if reflected else [self, other])
    method.__name__ = f"__{'r' if reflected else ''}{name}__"
    return method


class Remote:
    """Côté JUGE : référence vers un objet du processus apprenant (fonction, classe, instance, générateur...)."""

    __slots__ = ("_learnai_ref",)

    def __init__(self, ref):
        object.__setattr__(self, "_learnai_ref", ref)

    def __getattr__(self, name):
        return _remote_call("getattr", name, [self])

    def __setattr__(self, name, value):
        _remote_call("setattr", name, [self, value])

    def __delattr__(self, name):
        _remote_call("delattr", name, [self])

    def __call__(self, *args, **kwargs):
        return _remote_call("call", None, [self, *args], kwargs)

    def __repr__(self):
        return _checked(_remote_call("unary", "repr", [self]), str, "repr()")

    def __str__(self):
        return _checked(_remote_call("unary", "str", [self]), str, "str()")

    def __len__(self):
        return _checked(_remote_call("unary", "len", [self]), int, "len()")

    def __bool__(self):
        return _checked(_remote_call("unary", "bool", [self]), bool, "bool()")

    def __hash__(self):
        return _checked(_remote_call("unary", "hash", [self]), int, "hash()")

    def __int__(self):
        return _checked(_remote_call("unary", "int", [self]), int, "int()")

    def __float__(self):
        return _checked(_remote_call("unary", "float", [self]), float, "float()")

    def __index__(self):
        return _checked(_remote_call("unary", "index", [self]), int, "index()")

    def __neg__(self):
        return _remote_call("unary", "neg", [self])

    def __pos__(self):
        return _remote_call("unary", "pos", [self])

    def __abs__(self):
        return _remote_call("unary", "abs", [self])

    def __invert__(self):
        return _remote_call("unary", "invert", [self])

    def __iter__(self):
        iterator = _remote_call("unary", "iter", [self])
        if type(iterator) is not Remote:
            yield from iterator
            return
        while True:
            try:
                item = _remote_call("unary", "next", [iterator])
            except StopIteration:
                return
            yield item

    def __next__(self):
        return _remote_call("unary", "next", [self])

    def __getitem__(self, key):
        return _remote_call("binary", "getitem", [self, key])

    def __setitem__(self, key, value):
        _remote_call("setitem", None, [self, key, value])

    def __delitem__(self, key):
        _remote_call("binary", "delitem", [self, key])

    def __contains__(self, item):
        return _checked(_remote_call("binary", "contains", [self, item]), bool, "'in'")

    def __instancecheck__(self, instance):
        return _checked(_remote_call("isinstance", None, [instance, self]), bool, "isinstance()")

    def __subclasscheck__(self, subclass):
        return _checked(_remote_call("issubclass", None, [subclass, self]), bool, "issubclass()")

    __eq__, __ne__ = _compare("eq"), _compare("ne")
    __lt__, __le__, __gt__, __ge__ = _compare("lt"), _compare("le"), _compare("gt"), _compare("ge")


for _name in ("add", "sub", "mul", "truediv", "floordiv", "mod", "pow", "matmul", "and", "or", "xor", "lshift",
              "rshift"):
    setattr(Remote, f"__{_name}__", _forward(_name))
    setattr(Remote, f"__r{_name}__", _forward(_name, reflected=True))
del _name


class MirrorMeta(type):
    """Métaclasse des classes MIROIRS (story #302) : `isinstance(objet de l'apprenant, Miroir)` est demandé à
    l'apprenant ; une vraie exception miroir du juge se vérifie normalement."""

    def __instancecheck__(cls, instance):
        if type(instance) is Remote:
            return _checked(_remote_call("isinstance", None, [instance, cls]), bool, "isinstance()")
        return type.__instancecheck__(cls, instance)

    def __subclasscheck__(cls, subclass):
        if type(subclass) is Remote:
            return _checked(_remote_call("issubclass", None, [subclass, cls]), bool, "issubclass()")
        return type.__subclasscheck__(cls, subclass)


def _mirror_getattr(self, name):
    """Attribut d'une exception miroir absent chez le juge : relu sur l'exception d'origine, chez l'apprenant."""
    remote = self.__dict__.get("_learnai_remote")
    if remote is None or name.startswith("__"):
        raise AttributeError(name)
    return _remote_call("getattr", name, [remote])


def mirror_class(name, ref, parent, native=None):
    """Classe MIROIR d'une classe d'exception de l'apprenant (même nom, dérivée de `parent`, et de la classe native
    la plus proche si `parent` n'en dérive pas : héritage multiple de l'apprenant, ex. class E(MyError, ValueError)).
    Pur."""
    namespace = {"__module__": "learner", "__qualname__": name, "_learnai_ref": ref, "__getattr__": _mirror_getattr}
    if native is not None and not issubclass(parent, native):
        try:
            return MirrorMeta(name, (parent, native), dict(namespace))
        except TypeError:  # dispositions incompatibles (KeyError + OSError...) : la classe parente seule
            pass
    return MirrorMeta(name, (parent,), namespace)


def exportable(value, builtins_dict):
    """Story #302 (pur) : fonction d'un test que le code de l'apprenant peut appeler (exécutée dans le juge) ?
    Fonctions et lambdas, méthodes liées, fonctions natives hors DENIED_CALLBACKS, types simples, functools.partial
    d'une fonction admise. Jamais une classe quelconque ni un objet non appelable."""
    kind = type(value)
    if kind in (types.FunctionType, types.MethodType):
        return True
    if kind in (types.BuiltinFunctionType, types.MethodDescriptorType):
        owner = getattr(value, "__self__", None)
        name = getattr(value, "__name__", "")
        if owner is None or type(owner) is types.ModuleType:
            return name not in DENIED_CALLBACKS
        return True  # méthode native liée à un objet du test (results.append…)
    if kind is type:
        return value in SAFE_CALLBACK_TYPES
    if kind.__name__ == "partial" and kind.__module__ == "functools":
        return exportable(value.func, builtins_dict)
    return False


def judge_object_kind(value, module=TEST_MODULE, module_of=type.__dict__["__module__"].__get__):
    """Story #325 (pur) : nature d'un objet du JUGE transmissible au code de l'apprenant par mandataire (tag "o") :
    "class" (classe définie par un test), "instance" (instance d'une telle classe), "iterator" (générateur,
    itérateur natif : seulement iter/next), None sinon (module, classe quelconque, exception, cadre...)."""
    kind = type(value)
    if kind is type:
        if module_of(value) == module and not issubclass(value, BaseException):
            return "class"
        return None
    if kind is types.GeneratorType:
        return "iterator"
    if type(kind) is type and module_of(kind) == module and not issubclass(kind, BaseException):
        return "instance"
    if type(kind) is type and module_of(kind) == "builtins" and class_name(kind).endswith("iterator") \
            and "__next__" in kind.__dict__:
        return "iterator"
    return None


OBJECT_UNARY = {"instance": frozenset(("len", "bool", "str", "repr", "hash", "iter", "next", "neg", "pos", "abs",
                                       "int", "float", "index", "invert")),
                "class": frozenset(("bool", "str", "repr", "hash")),
                "iterator": frozenset(("iter", "next", "repr", "str", "bool"))}


def public_name(name):
    """Attribut accessible depuis le code de l'apprenant sur un objet du test : identifiant sans « _ » initial. Pur."""
    return type(name) is str and name.isidentifier() and not name.startswith("_")


class Channel:
    """Côté JUGE : envoi d'un message (json du juge), réception d'un message relu par le json du juge. Une ligne
    illisible est ignorée (au plus MAX_SKIPPED_LINES de suite) ; tube fermé ou ligne trop longue => LearnerGone."""

    def __init__(self, read_fd, write_fd, output_limit=MAX_OUTPUT_CHARS):
        self.reader = LineReader(read_fd)
        self.write_fd = write_fd
        self.output_parts, self.output_size, self.output_limit = [], 0, output_limit
        self.output_truncated = False

    def absorb(self, message):
        """Story #325 : True si `message` est une sortie de l'apprenant (["out", texte, tronqué]), alors cumulée
        (au plus `output_limit` caractères, toutes générations d'apprenant confondues)."""
        if type(message) is not list or len(message) != 3 or message[0] != "out":
            return False
        text, truncated = message[1], message[2]
        if type(text) is str:
            room = self.output_limit - self.output_size
            if len(text) > room:
                self.output_truncated = True
                text = text[:max(room, 0)]
            if text:
                self.output_parts.append(text)
                self.output_size += len(text)
        if truncated is True:
            self.output_truncated = True
        return True

    def output_text(self):
        """(sortie cumulée de l'apprenant, tronquée ?)."""
        return "".join(self.output_parts), self.output_truncated

    def send(self, message):
        try:
            write_all(self.write_fd, (json.dumps(message) + "\n").encode("utf-8"))
        except (OSError, ValueError):
            raise LearnerGone("the program stopped") from None

    def raw_line(self):
        try:
            line = self.reader.line()
        except OSError:
            line = None
        if line is None:
            raise LearnerGone("the program stopped")
        return line

    def receive(self):
        skipped = 0
        while skipped < MAX_SKIPPED_LINES:
            message = parse_message(self.raw_line())
            if message is None:
                skipped += 1
                continue
            if self.absorb(message):
                continue  # sortie de l'apprenant : jamais une réponse
            if message[0] == "gone":
                raise LearnerGone("the program stopped")
            return message
        raise LearnerGone("the program sent an invalid answer")


class JudgeLink:
    """Côté JUGE : appels au processus apprenant (arguments simples par valeur, références par numéro, fonctions du
    test exportées), réponses relues en VRAIS objets du juge ou exceptions reconstruites (miroirs), rappels servis."""

    def __init__(self, channel, builtins_dict, modules=None, arrays=None, frames=None):
        self.channel, self.builtins = channel, builtins_dict
        self.modules = modules if modules is not None else (lambda name: None)
        self.arrays = arrays if arrays is not None else (lambda dtype, shape, values: None)
        self.frames = frames if frames is not None else (lambda kind, index, columns: None)
        self.exports, self.export_ids = [], {}
        self.objects, self.object_ids = [], {}
        self.unary, self.binary = learner_operations()
        self.remotes, self.mirrors = {}, {}
        self.epoch = 0
        self.depth = 0
        self.broken = False
        self.callback_failures = []

    def reset(self):
        """Nouveau processus apprenant (relancé après un délai dépassé) : ses numéros de référence repartent de zéro."""
        self.remotes, self.mirrors = {}, {}
        self.broken = False
        self.depth = 0
        self.callback_failures = []
        self.epoch += 1

    def install(self):
        global _link
        _link = self
        return self

    # valeurs
    def reference(self, value):
        kind = type(value)
        if kind is Remote:
            return ["r", _ref(value)]
        if kind is MirrorMeta:
            return ["r", value.__dict__["_learnai_ref"]]
        if isinstance(value, BaseException) and type(value.__dict__.get("_learnai_remote")) is Remote:
            return ["r", _ref(value.__dict__["_learnai_remote"])]
        if exportable(value, self.builtins):
            known = self.export_ids.get(id(value))
            if known is None:
                if len(self.exports) >= MAX_REFERENCES:
                    raise OverflowError("Too many functions were passed to your code.")
                self.exports.append(value)
                known = self.export_ids[id(value)] = len(self.exports) - 1
            return ["j", known]
        array = numpy_value(value)
        if array is not None:  # tableau numpy d'un test : par valeur aussi (référence inutile chez l'apprenant)
            return ["a", [array[0], array[1], array[2], 0]]
        table = pandas_value(value)
        if table is not None:  # story #327 : table pandas d'un test : par valeur aussi
            return ["p", [table[0], table[1], table[2], 0]]
        kind_of_object = judge_object_kind(value)
        if kind_of_object is not None:
            known = self.object_ids.get(id(value))
            if known is None:
                if len(self.objects) >= MAX_REFERENCES:
                    raise OverflowError("Too many objects were passed to your code.")
                self.objects.append((value, kind_of_object))  # gardé en vie : son identifiant reste unique
                known = self.object_ids[id(value)] = len(self.objects) - 1
            return ["o", known]
        raise TypeError("Only plain values (numbers, strings, lists, dictionaries...), functions or objects of the "
                        "tests can be passed to your code.")

    def object_kind(self, value):
        """Nature d'un objet du juge déjà transmis à l'apprenant (None s'il ne l'a jamais été)."""
        known = self.object_ids.get(id(value))
        if known is None or self.objects[known][0] is not value:
            return None
        return self.objects[known][1]

    def resolve(self, number):
        remote = self.remotes.get(number)
        if remote is None:
            remote = self.remotes[number] = Remote(number)
        return remote

    def special(self, tag, body):
        if tag == "j":
            if type(body) is not int or not 0 <= body < len(self.exports):
                raise WireError("unknown function")
            return self.exports[body]
        if tag == "m":
            if type(body) is not list or len(body) != 2 or type(body[0]) is not str or type(body[1]) is not int:
                raise WireError("malformed module")
            module = self.modules(body[0])
            return module if module is not None else self.resolve(body[1])
        if tag == "o":
            if type(body) is not int or not 0 <= body < len(self.objects):
                raise WireError("unknown object")
            return self.objects[body][0]
        if tag == "a":
            dtype, shape, values, ref = array_parts(body)
            array = self.arrays(dtype, shape, array_values(values))
            return array if array is not None else self.resolve(ref)
        if tag == "p":
            kind, index, columns, ref = frame_parts(body)
            table = self.frames(kind, index, columns)
            return table if table is not None else self.resolve(ref)
        if tag == "x":
            return self.exception_class(body)
        raise WireError("malformed value")

    def exception_class(self, body):
        if type(body) is not list or len(body) != 2 or type(body[0]) is not list or type(body[1]) is not str:
            raise WireError("malformed class")
        chain, native = body
        if len(chain) > MAX_CLASS_CHAIN:
            raise WireError("malformed class")
        native_class = native_exception_class(native, self.builtins)
        parent = native_class
        for item in reversed(chain):
            if type(item) is not list or len(item) != 2 or type(item[0]) is not int or not valid_class_name(item[1]) \
                    or not 0 <= item[0] < MAX_REFERENCES:
                raise WireError("malformed class")
            known = self.mirrors.get(item[0])
            if known is None:
                known = self.mirrors[item[0]] = mirror_class(item[1], item[0], parent, native_class)
            parent = known
        return parent

    def load(self, wire):
        try:
            return from_wire(wire, self.resolve, special=self.special)
        except (WireError, RecursionError, TypeError):
            raise LearnerGone("the program sent an invalid answer") from None

    def dump(self, value):
        return to_wire(value, self.reference)

    # appels
    def call(self, op, name, values, kwargs=None):
        message = [op, name, [self.dump(value) for value in values]]
        if kwargs:
            message.append([[key, self.dump(value)] for key, value in kwargs.items()])
        if op != "global":
            self.epoch += 1  # du code de l'apprenant peut tourner : ses globales sont à relire
        if self.depth >= MAX_NESTING:
            raise RecursionError("Too many nested calls between the tests and your code.")
        self.depth += 1
        completed = False
        try:
            self.channel.send(message)
            kind, value = self.wait()
            completed = True
        finally:
            self.depth -= 1
            if not completed:
                # délai dépassé, rupture... pendant un appel : l'apprenant est peut-être encore occupé (désynchronisé)
                self.broken = True
        if kind == "raise":
            raise value
        return value

    def wait(self):
        while True:
            answer = self.channel.receive()
            kind = answer[0]
            if kind == "ok" and len(answer) == 2:
                return "ok", self.load(answer[1])
            if kind == "raise" and len(answer) in (3, 6):
                return "raise", self.error(answer)
            if kind == "callback" and len(answer) == 4:
                self.channel.send(self.run_callback(answer))
                continue
            if kind == "jop" and len(answer) == 5:
                self.channel.send(self.object_op(answer))
                continue
            raise LearnerGone("the program sent an invalid answer")

    def error(self, answer):
        """Exception du juge d'après une réponse ["raise", natif, message(, classe, instance, arguments)]."""
        if len(answer) == 6:
            cls = self.load(answer[3])
            args = self.load(answer[5])
            if isinstance(cls, type) and issubclass(cls, BaseException) and type(args) is tuple \
                    and not issubclass(cls, (LearnerGone, JudgeGone)):
                try:
                    error = cls(*args)
                except Exception:  # noqa: BLE001 : constructeur natif plus exigeant
                    error = None
                if isinstance(error, cls):
                    instance = self.load(answer[4])
                    if type(cls) is MirrorMeta and type(instance) is Remote:
                        error.__dict__["_learnai_remote"] = instance
                    return error
        return exception_from(answer[1], answer[2], self.builtins)

    def run_callback(self, answer):
        """Rappel demandé par le code de l'apprenant : fonction EXPORTÉE par le test, exécutée ici."""
        number, args, kwargs = answer[1], answer[2], answer[3]
        if type(number) is not int or not 0 <= number < len(self.exports) or type(args) is not list \
                or type(kwargs) is not list:
            raise LearnerGone("the program sent an invalid answer")
        function = self.exports[number]
        values = [self.load(arg) for arg in args]
        named = {}
        for pair in kwargs:
            if type(pair) is not list or len(pair) != 2 or type(pair[0]) is not str:
                raise LearnerGone("the program sent an invalid answer")
            named[pair[0]] = self.load(pair[1])
        try:
            return ["ok", self.dump(function(*values, **named))]
        except (LearnerGone, KeyboardInterrupt):
            raise  # fin de la correction / délai du test dépassé : jamais rendus au code de l'apprenant
        except AssertionError as error:
            self.callback_failures.append(error)  # l'apprenant ne peut pas « avaler » l'échec d'un test
            return ["raise", "AssertionError", exception_message(error)]
        except BaseException as error:  # noqa: BLE001 : rendue au code de l'apprenant (classe native + message)
            return ["raise", builtin_exception_name(error, self.builtins), exception_message(error)]

    def object_op(self, answer):
        """Story #325 : opération du code de l'apprenant sur un OBJET DU TEST (["jop", op, nom, valeurs, nommés]),
        exécutée ici ; réponse ["ok", valeur] ou ["raise", natif, message]."""
        op, name, args, kwargs = answer[1], answer[2], answer[3], answer[4]
        if type(op) is not str or type(args) is not list or not args or type(kwargs) is not list:
            raise LearnerGone("the program sent an invalid answer")
        values = [self.load(arg) for arg in args]
        named = {}
        for pair in kwargs:
            if type(pair) is not list or len(pair) != 2 or type(pair[0]) is not str:
                raise LearnerGone("the program sent an invalid answer")
            named[pair[0]] = self.load(pair[1])
        try:
            return ["ok", self.dump(self.apply_object_op(op, name, values, named))]
        except (LearnerGone, KeyboardInterrupt):
            raise
        except AssertionError as error:
            self.callback_failures.append(error)
            return ["raise", "AssertionError", exception_message(error)]
        except BaseException as error:  # noqa: BLE001 : rendue au code de l'apprenant (classe native + message)
            return ["raise", builtin_exception_name(error, self.builtins), exception_message(error)]

    def apply_object_op(self, op, name, values, named):
        """Opération permise sur un objet du test (sinon AttributeError/TypeError rendue à l'apprenant) : attributs
        PUBLICS d'une instance ou d'une classe du test, appel, opérateurs d'une instance, iter/next d'un itérateur."""
        target, kind = values[0], self.object_kind(values[0])
        if op in ("getattr", "setattr", "delattr"):
            if kind not in (("instance", "class") if op == "getattr" else ("instance",)):
                raise TypeError("This operation is not allowed on an object of the tests.")
            if not public_name(name):
                raise AttributeError(f"'{name}' is not accessible from your code" if type(name) is str else "")
            if op == "getattr":
                return getattr(target, name)
            if op == "setattr" and len(values) == 2:
                return setattr(target, name, values[1])
            if op == "delattr" and len(values) == 1:
                return delattr(target, name)
        elif op == "call" and kind in ("instance", "class"):
            return target(*values[1:], **named)
        elif op == "unary" and len(values) == 1 and kind is not None and name in OBJECT_UNARY[kind]:
            return self.unary[name](target)
        elif op == "binary" and len(values) == 2 and name in self.binary \
                and "instance" in (kind, self.object_kind(values[1])):
            return self.binary[name](values[0], values[1])
        elif op == "setitem" and len(values) == 3 and kind == "instance":
            target[values[1]] = values[2]
            return None
        elif op == "isinstance" and len(values) == 2 and self.object_kind(values[1]) == "class":
            return isinstance(values[0], values[1])
        raise TypeError("This operation is not allowed on an object of the tests.")

    def take_callback_failure(self):
        """Première assertion échouée dans un rappel depuis le dernier appel (None sinon) ; remet la liste à zéro."""
        failures, self.callback_failures = self.callback_failures, []
        return failures[0] if failures else None


class LiveScope(dict):
    """Portée d'un test (story #302) : les noms globaux du code de l'apprenant sont relus chez lui quand du code de
    l'apprenant a pu tourner depuis la dernière lecture ; un nom absent (ni du test, ni natif) est cherché chez lui ;
    un nom affecté ou supprimé par le test lui appartient (plus jamais relu)."""

    __slots__ = ("_link", "_fresh", "_absent", "_natives")

    def __init__(self, link, base, names):
        dict.__init__(self, base)
        self._link = link
        self._fresh = {}
        self._absent = {}
        natives = base.get("__builtins__")
        if type(natives) is types.ModuleType:
            natives = natives.__dict__
        self._natives = natives if type(natives) is dict else {}
        for name, value in names:
            dict.__setitem__(self, name, value)
            if type(value) is not types.ModuleType:
                self._fresh[name] = link.epoch

    def _fetch(self, key):
        try:
            value = self._link.call("global", key, [])
        except NameError:
            return False, None
        return True, value

    def __getitem__(self, key):
        stamp = self._fresh.get(key)
        if stamp is not None:
            if stamp != self._link.epoch:
                found, value = self._fetch(key)
                if not found:
                    self._fresh.pop(key, None)
                    dict.pop(self, key, None)
                    raise KeyError(key)
                dict.__setitem__(self, key, value)
                self._fresh[key] = self._link.epoch
            return dict.__getitem__(self, key)
        if dict.__contains__(self, key):
            return dict.__getitem__(self, key)
        if type(key) is not str or key.startswith("__") or key in self._natives \
                or self._absent.get(key) == self._link.epoch:
            raise KeyError(key)
        found, value = self._fetch(key)
        if not found:
            self._absent[key] = self._link.epoch
            raise KeyError(key)
        dict.__setitem__(self, key, value)
        self._fresh[key] = self._link.epoch
        return value

    def get(self, key, default=None):
        try:
            return self[key]
        except KeyError:
            return default

    def __setitem__(self, key, value):
        self._fresh.pop(key, None)
        dict.__setitem__(self, key, value)

    def __delitem__(self, key):
        self._fresh.pop(key, None)
        dict.__delitem__(self, key)


# --- Côté APPRENANT ----------------------------------------------------------------------------------------------

UNARY_OPERATIONS = ("len", "bool", "str", "repr", "hash", "iter", "next", "neg", "pos", "abs", "int", "float",
                    "index", "invert")
BINARY_OPERATIONS = ("getitem", "delitem", "contains", "eq", "ne", "lt", "le", "gt", "ge", "add", "sub", "mul",
                     "truediv", "floordiv", "mod", "pow", "matmul", "and", "or", "xor", "lshift", "rshift")


def learner_operations():
    """Fonctions NATIVES des opérations demandées par le juge (capturées avant le code de l'apprenant)."""
    import operator
    unary = {"len": len, "bool": bool, "str": str, "repr": repr, "hash": hash, "iter": iter, "next": next,
             "neg": operator.neg, "pos": operator.pos, "abs": abs, "int": int, "float": float,
             "index": operator.index, "invert": operator.invert}
    binary = {"getitem": operator.getitem, "delitem": operator.delitem, "contains": operator.contains}
    for name in BINARY_OPERATIONS:
        if name not in binary:
            binary[name] = getattr(operator, name + "_" if name in ("and", "or") else name)
    return unary, binary


class JudgeProxy:
    """Côté APPRENANT : fonction d'un test (story #302). L'appeler l'exécute DANS LE JUGE."""

    __slots__ = ("_learnai_number", "_learnai_link")

    def __init__(self, number, link):
        object.__setattr__(self, "_learnai_number", number)
        object.__setattr__(self, "_learnai_link", link)

    def __call__(self, *args, **kwargs):
        return object.__getattribute__(self, "_learnai_link").callback(
            object.__getattribute__(self, "_learnai_number"), args, kwargs)

    def __setattr__(self, name, value):
        raise AttributeError("a function of the tests cannot be changed")

    def __repr__(self):
        return "<function of the tests>"


def _object_op(proxy, op, name, values, kwargs=None):
    return object.__getattribute__(proxy, "_learnai_link").object_op(op, name, values, kwargs)


def _object_unary(name):
    def method(self):
        return _object_op(self, "unary", name, [self])
    method.__name__ = f"__{name}__"
    return method


def _object_binary(name, reflected=False):
    def method(self, other):
        return _object_op(self, "binary", name, [other, self] if reflected else [self, other])
    method.__name__ = f"__{'r' if reflected else ''}{name}__"
    return method


class JudgeObject:
    """Côté APPRENANT (story #325) : objet d'un test (instance ou classe définie par le test, itérateur du juge).
    Chaque opération s'exécute DANS LE JUGE, qui ne permet que les attributs publics, l'appel, les opérateurs et
    l'itération ; rendu au juge, c'est l'objet d'origine."""

    __slots__ = ("_learnai_number", "_learnai_link")

    def __init__(self, number, link):
        object.__setattr__(self, "_learnai_number", number)
        object.__setattr__(self, "_learnai_link", link)

    def __getattr__(self, name):
        return _object_op(self, "getattr", name, [self])

    def __setattr__(self, name, value):
        _object_op(self, "setattr", name, [self, value])

    def __delattr__(self, name):
        _object_op(self, "delattr", name, [self])

    def __call__(self, *args, **kwargs):
        return _object_op(self, "call", None, [self, *args], kwargs)

    def __iter__(self):
        return _object_op(self, "unary", "iter", [self])

    def __setitem__(self, key, value):
        _object_op(self, "setitem", None, [self, key, value])

    def __instancecheck__(self, instance):
        return _object_op(self, "isinstance", None, [instance, self])


for _name in ("len", "bool", "str", "repr", "hash", "next", "neg", "pos", "abs", "int", "float", "index", "invert"):
    setattr(JudgeObject, f"__{_name}__", _object_unary(_name))
for _name in ("getitem", "delitem", "contains", "eq", "ne", "lt", "le", "gt", "ge"):
    setattr(JudgeObject, f"__{_name}__", _object_binary(_name))
for _name in ("add", "sub", "mul", "truediv", "floordiv", "mod", "pow", "matmul", "and", "or", "xor", "lshift",
              "rshift"):
    setattr(JudgeObject, f"__{_name}__", _object_binary(_name))
    setattr(JudgeObject, f"__r{_name}__", _object_binary(_name, reflected=True))
del _name


def numpy_value(value, budget=None, module_of=type.__dict__["__module__"].__get__):
    """Story #325 : tableau (ou scalaire) numpy de booléens, entiers ou flottants -> (type, forme|None, valeurs en
    forme du protocole) ; None si ce n'en est pas un (ou s'il est trop grand : il restera une référence). N'importe
    jamais numpy."""
    kind = type(value)
    if module_of(kind) != "numpy":
        return None
    try:
        dtype = value.dtype
        if type(dtype.kind) is not str or dtype.kind not in ARRAY_KINDS or type(dtype.str) is not str \
                or not valid_dtype(dtype.str):
            return None
        if class_name(kind) == "ndarray":
            shape = [int(n) for n in value.shape]
            data = value.ravel().tolist()
        elif value.ndim == 0 and hasattr(value, "item"):
            shape, data = None, [value.item()]
        else:
            return None
        if type(data) is not list:
            return None
        budget = budget if budget is not None else [MAX_WIRE_ITEMS]
        items = [to_wire(item, _refuse, budget) for item in data]
    except Exception:  # noqa: BLE001 : tableau d'un autre type, trop grand... => référence
        return None
    if any(item[0] not in ("b", "i", "f") for item in items):
        return None
    return dtype.str, shape, items


def pandas_value(value, budget=None, module_of=type.__dict__["__module__"].__get__):
    """Story #327 : DataFrame ou Series pandas -> (nature, index, colonnes) en forme du protocole (corps du tag "p"
    sans la référence) ; None si ce n'en est pas une, si une valeur, un nom ou l'index n'est pas simple, si une
    colonne est d'un autre type (objets non simples, intervalles, périodes, chaînes « string »...) ou si elle est trop
    grande : elle restera une référence. Story #351 : dates AVEC fuseau nommé et colonnes nullables (Int64, UInt8,
    Float64, boolean...) passent par valeur. N'importe jamais pandas."""
    kind = type(value)
    module = module_of(kind)
    if type(module) is not str or not module.startswith("pandas."):
        return None
    name = class_name(kind)
    if name not in ("DataFrame", "Series"):
        return None
    budget = budget if budget is not None else [MAX_WIRE_ITEMS]
    try:
        index = value.index
        if class_name(type(index)) == "RangeIndex" and index.start == 0 and index.step == 1 \
                and getattr(index, "name", None) is None:
            wire_index = None
        elif _zoned_dtype_of(getattr(index, "dtype", None)) is not None:  # story #351 : index de dates avec fuseau
            dtype_text, zone = _zoned_dtype_of(index.dtype)
            wire_index = [to_wire(index.name, _refuse, budget), _int_wire(index.array.asi8, budget), dtype_text, zone]
        elif _time_dtype_of(getattr(index, "dtype", None)) is not None:  # story #339 : index de dates/durées sans fuseau
            wire_index = [to_wire(index.name, _refuse, budget), _time_wire(index, budget),
                          _time_dtype_of(index.dtype)]
        else:
            wire_index = [to_wire(index.name, _refuse, budget), [to_wire(item, _refuse, budget)
                                                                 for item in index.tolist()]]
        if name == "Series":
            columns = [_column_wire(value.name, value, budget)]
        else:
            columns = [_column_wire(label, value.iloc[:, position], budget)
                       for position, label in enumerate(value.columns.tolist())]
    except Exception:  # noqa: BLE001 : table d'un autre type, trop grande... => référence
        return None
    if any(column is None for column in columns):
        return None
    body = ["series" if name == "Series" else "frame", wire_index, columns]
    try:
        frame_parts(body + [0])  # même contrôle que chez le destinataire : jamais une table refusée là-bas
    except WireError:
        return None
    return body[0], body[1], body[2]


def _time_dtype_of(dtype, module_of=type.__dict__["__module__"].__get__):
    """Story #339 : texte du type numpy de dates/durées sans fuseau d'un dtype (None sinon). N'importe rien."""
    owner = module_of(type(dtype))
    if type(owner) is not str or not (owner == "numpy" or owner.startswith("numpy.")):
        return None
    text = getattr(dtype, "str", None)
    return text if getattr(dtype, "kind", None) in ("M", "m") and valid_time_dtype(text) else None


def _zone_name(zone):
    """Story #351 : nom IANA d'un fuseau (zoneinfo : key, pytz : zone ; UTC de datetime) ; None sinon. N'importe
    rien."""
    for attribute in ("key", "zone"):
        name = getattr(zone, attribute, None)
        if valid_zone(name):
            return name
    try:
        text = str(zone)
    except Exception:  # noqa: BLE001
        return None
    return "UTC" if text == "UTC" else None


def _zoned_dtype_of(dtype, module_of=type.__dict__["__module__"].__get__):
    """Story #351 : ("<M8[unité]", fuseau) d'un DatetimeTZDtype de pandas à fuseau NOMMÉ (None sinon : décalage fixe,
    fuseau d'une autre bibliothèque => référence). N'importe rien."""
    owner = module_of(type(dtype))
    if type(owner) is not str or not owner.startswith("pandas.") or class_name(type(dtype)) != "DatetimeTZDtype":
        return None
    unit, zone = getattr(dtype, "unit", None), _zone_name(getattr(dtype, "tz", None))
    text = "<M8[%s]" % unit if type(unit) is str else None
    return (text, zone) if valid_time_dtype(text) and zone is not None else None


def _int_wire(values, budget):
    """Story #351 : entiers int64 (tableau numpy) en forme du protocole."""
    data = values.tolist()
    if type(data) is not list or any(type(item) is not int for item in data):
        raise TypeError("not a plain value")
    return [to_wire(item, _refuse, budget) for item in data]


def _nullable_wire(label, column, dtype_name, budget):
    """Story #351 : colonne nullable -> [nom, type, valeurs (None = absente)] ; valeurs relues par to_wire (types
    exacts) et contrôlées par frame_parts avant l'envoi."""
    data, missing = column.tolist(), column.isna().tolist()
    if type(data) is not list or type(missing) is not list or len(data) != len(missing):
        raise TypeError("not a plain value")
    return [to_wire(label, _refuse, budget), dtype_name,
            [to_wire(None if absent is True else _python_scalar(item), _refuse, budget)
             for item, absent in zip(data, missing)]]


def _python_scalar(item, module_of=type.__dict__["__module__"].__get__):
    """Story #351 : scalaire numpy (numpy.int64...) -> valeur Python exacte (item()) ; le reste tel quel (to_wire
    refusera tout type non simple)."""
    owner = module_of(type(item))
    if type(owner) is str and (owner == "numpy" or owner.startswith("numpy.")):
        value = item.item()
        return value if type(value) in (bool, int, float) else item
    return item


def _time_wire(values, budget):
    """Story #339 : dates/durées (colonne ou index) -> entiers int64 en forme du protocole (NaT = NAT)."""
    data = values.to_numpy().view("<i8").tolist()
    if type(data) is not list:
        raise TypeError("not a plain value")
    return [to_wire(item, _refuse, budget) for item in data]


def _category_wire(label, column, budget, module_of=type.__dict__["__module__"].__get__):
    """Story #339 : colonne de catégories (CategoricalDtype de pandas) de catégories simples -> [nom, "category",
    codes, [catégories, ordonné]] ; None si ce n'en est pas une (ou catégories non simples : référence)."""
    dtype = column.dtype
    owner = module_of(type(dtype))
    if type(owner) is not str or not owner.startswith("pandas.") or class_name(type(dtype)) != "CategoricalDtype":
        return None
    categories = dtype.categories.tolist()
    codes = column.cat.codes.tolist()
    ordered = dtype.ordered
    if type(categories) is not list or type(codes) is not list or type(ordered) is not bool:
        return None
    return [to_wire(label, _refuse, budget), CATEGORY_DTYPE, [to_wire(code, _refuse, budget) for code in codes],
            [[to_wire(item, _refuse, budget) for item in categories], ordered]]


def _column_wire(label, column, budget, module_of=type.__dict__["__module__"].__get__):
    dtype = column.dtype
    owner = module_of(type(dtype))
    if type(owner) is str and owner.startswith("pandas."):
        zoned = _zoned_dtype_of(dtype)
        if zoned is not None:  # story #351 : dates avec fuseau = instants UTC (int64) + nom du fuseau
            return [to_wire(label, _refuse, budget), zoned[0], _int_wire(column.array.asi8, budget), zoned[1]]
        name = getattr(dtype, "name", None)
        if type(name) is str and name in NULLABLE_DTYPES:  # story #351 : Int64, Float64, boolean...
            return _nullable_wire(label, column, name, budget)
        return _category_wire(label, column, budget)  # story #339 ; autre type propre à pandas => référence
    if type(owner) is not str or not (owner == "numpy" or owner.startswith("numpy.")):
        return None  # type d'une autre bibliothèque : référence
    time_dtype = _time_dtype_of(dtype)
    if time_dtype is not None:  # story #339 : dates/durées sans fuseau
        return [to_wire(label, _refuse, budget), time_dtype, _time_wire(column, budget)]
    kind = getattr(dtype, "kind", None)
    if kind == OBJECT_DTYPE:
        type_name = OBJECT_DTYPE
    elif type(kind) is str and kind in ARRAY_KINDS and type(dtype.str) is str and valid_dtype(dtype.str):
        type_name = dtype.str
    else:
        return None
    data = column.tolist()
    if type(data) is not list:
        return None
    return [to_wire(label, _refuse, budget), type_name, [to_wire(item, _refuse, budget) for item in data]]


def _refuse(value):
    raise TypeError("not a plain value")


class LearnerLink:
    """Côté APPRENANT : sert les opérations du juge sur les objets du code de l'apprenant, et ses rappels vers les
    fonctions du test. TOUT ce qui sert après le début du code de l'apprenant est pris ici à la construction
    (fonctions natives, json) : modifier un module ou les builtins depuis son code ne change pas le protocole (et ne
    pourrait de toute façon fausser que les réponses de son propre processus, relues strictement par le juge).

    restore() : rétablit les builtins après chaque passage du code de l'apprenant ; extra_ops : {op: fonction()}
    (ex. "finish" = sortie capturée) ; builtins_dict : builtins d'origine (noms des exceptions natives)."""

    def __init__(self, rpc_in, rpc_out, builtins_dict, restore=None, extra_ops=None):
        self.reader = LineReader(rpc_in)
        self.out = rpc_out
        self.builtins = builtins_dict
        self.restore = restore if restore is not None else (lambda: None)
        self.extra_ops = dict(extra_ops or {})
        self.namespace = {}
        self.refs, self.memo = [], {}
        self.depth = 0
        self.unary, self.binary = learner_operations()
        self.dumps, self.loads = json.dumps, json.loads
        self.natives = (getattr, setattr, delattr, isinstance, issubclass, len, type, id, str)
        self.module_type = type(sys)
        self.judge_objects = {}
        self.output_sent, self.output_closed = 0, False

    def output(self, text, len_=len, type_=type, str_=str):
        """Story #325 : sortie affichée par le code de l'apprenant, transmise au juge AUSSITÔT (au plus
        MAX_OUTPUT_CHARS caractères, puis une marque « tronqué ») : rien n'est perdu si ce processus est tué."""
        if self.output_closed or type_(text) is not str_ or not text:
            return
        room = MAX_OUTPUT_CHARS - self.output_sent
        truncated = len_(text) > room
        part = str.__getitem__(text, slice(0, room)) if truncated else text
        self.output_sent += len_(part)
        self.output_closed = truncated
        try:
            self.send(["out", part, truncated])
        except (OSError, ValueError):
            self.output_closed = True

    # valeurs
    def number(self, value):
        known = self.memo.get(id(value))
        if known is not None:
            return known
        if len(self.refs) >= MAX_REFERENCES:
            raise OverflowError("Too many objects were passed to the tests.")
        self.refs.append(value)  # gardé en vie : son identifiant reste unique
        known = self.memo[id(value)] = len(self.refs) - 1
        return known

    def reference(self, value):
        kind = type(value)
        if kind is JudgeProxy:
            return ["j", object.__getattribute__(value, "_learnai_number")]
        if kind is JudgeObject:
            return ["o", object.__getattribute__(value, "_learnai_number")]
        if kind is self.module_type:
            name = value.__dict__.get("__name__")
            return ["m", [name if type(name) is str else "", self.number(value)]]
        if isinstance(value, type) and issubclass(value, BaseException):
            chain, native = exception_chain(value, self.builtins, self.number)
            return ["x", [chain, native]]
        array = numpy_value(value)
        if array is not None:
            return ["a", [array[0], array[1], array[2], self.number(value)]]
        table = pandas_value(value)
        if table is not None:
            return ["p", [table[0], table[1], table[2], self.number(value)]]
        return ["r", self.number(value)]

    def resolve(self, number):
        if number >= len(self.refs):
            raise WireError("unknown reference")
        return self.refs[number]

    def special(self, tag, body):
        if tag == "j" and type(body) is int and 0 <= body < MAX_REFERENCES:
            return JudgeProxy(body, self)
        if tag == "a":
            dtype, shape, values, _ = array_parts(body)
            return numpy_array(dtype, shape, array_values(values))
        if tag == "p":
            kind, index, columns, _ = frame_parts(body)
            return pandas_object(kind, index, columns)
        if tag == "o" and type(body) is int and 0 <= body < MAX_REFERENCES:
            known = self.judge_objects.get(body)
            if known is None:
                known = self.judge_objects[body] = JudgeObject(body, self)
            return known
        raise WireError("malformed value")

    def dump(self, value):
        return to_wire(value, self.reference)

    def load(self, wire):
        return from_wire(wire, self.resolve, special=self.special)

    def send(self, message):
        write_all(self.out, (self.dumps(message) + "\n").encode("utf-8"))

    def next_message(self):
        """Prochain message du juge, None à la fin du tube."""
        while True:
            line = self.reader.line()
            if line is None:
                return None
            message = parse_message(line, self.loads)
            if message is not None:
                return message

    def raise_answer(self, error):
        """["raise", natif, message, classe, instance, arguments] d'une exception du code de l'apprenant (lue par
        les descripteurs natifs : aucune méthode de l'apprenant n'est appelée pour la décrire)."""
        try:
            native = builtin_exception_name(error, self.builtins)
            message = exception_message(error)
            args = error_args(error)
            return ["raise", native, message, self.reference(type(error)), self.reference(error),
                    self.dump(args if type(args) is tuple else ())]
        except BaseException:  # noqa: BLE001 : arguments non transmissibles => classe native + message seulement
            self.restore()
            try:
                return ["raise", builtin_exception_name(error, self.builtins), exception_message(error)]
            except BaseException:  # noqa: BLE001
                return ["raise", "Exception", ""]

    # service
    def serve(self, message):
        """Réponse à UNE opération du juge."""
        getattr_, setattr_, delattr_, isinstance_, issubclass_, len_, _, _, _ = self.natives
        try:
            op, name = message[0], message[1]
            values = [self.load(value) for value in message[2]]
            if op == "getattr":
                result = getattr_(values[0], name)
            elif op == "setattr":
                result = setattr_(values[0], name, values[1])
            elif op == "delattr":
                result = delattr_(values[0], name)
            elif op == "call":
                kwargs = {pair[0]: self.load(pair[1]) for pair in message[3]} if len_(message) > 3 else {}
                result = values[0](*values[1:], **kwargs)
            elif op == "unary":
                result = self.unary[name](values[0])
            elif op == "binary":
                result = self.binary[name](values[0], values[1])
            elif op == "setitem":
                values[0][values[1]] = values[2]
                result = None
            elif op == "isinstance":
                result = isinstance_(values[0], values[1])
            elif op == "issubclass":
                result = issubclass_(values[0], values[1])
            elif op == "global":
                if type(name) is not str or name.startswith("__") or name not in self.namespace:
                    raise NameError(name)
                result = self.namespace[name]
            elif op in self.extra_ops:
                result = self.extra_ops[op]()
            else:
                raise TypeError("unknown operation")
            answer = ["ok", self.dump(result)]
        except BaseException as error:  # noqa: BLE001 - l'erreur est rendue au juge
            self.restore()
            answer = self.raise_answer(error)
        self.restore()
        return answer

    def callback(self, number, args, kwargs):
        """Appel d'une fonction du test par le code de l'apprenant : demandé au juge, qui peut à son tour appeler des
        objets de l'apprenant (servis ici) avant de répondre."""
        return self.ask(["callback", number, [self.dump(arg) for arg in args],
                         [[key, self.dump(value)] for key, value in kwargs.items()]])

    def object_op(self, op, name, values, kwargs=None):
        """Story #325 : opération sur un objet d'un test, demandée au juge (même boucle que les rappels)."""
        return self.ask(["jop", op, name, [self.dump(value) for value in values],
                         [[key, self.dump(value)] for key, value in (kwargs or {}).items()]])

    def ask(self, message):
        """Envoie une demande au juge et sert ses opérations jusqu'à sa réponse."""
        if self.depth >= MAX_NESTING:
            raise RecursionError("Too many nested calls between your code and the tests.")
        self.send(message)
        self.depth += 1
        try:
            while True:
                message = self.next_message()
                if message is None:
                    raise JudgeGone("the tests stopped")
                if message[0] == "ok" and len(message) == 2:
                    return self.load(message[1])
                if message[0] == "raise" and len(message) == 3:
                    raise exception_from(message[1], message[2], self.builtins)
                self.send(self.serve(message))
        finally:
            self.depth -= 1

    def run(self):
        """Sert les opérations du juge jusqu'à la fin du tube."""
        while True:
            message = self.next_message()
            if message is None:
                return
            try:
                self.send(self.serve(message))
            except (OSError, ValueError):
                return

    def names(self, namespace):
        """Noms globaux du code de l'apprenant pour les tests : [[nom, forme]] (valeur trop grande => absente)."""
        self.namespace = namespace
        names = []
        for key, value in list(dict.items(namespace)):
            if type(key) is not str or key.startswith("__"):
                continue
            try:
                names.append([key, self.dump(value)])
            except Exception:  # noqa: BLE001
                self.restore()
        self.restore()
        return names
