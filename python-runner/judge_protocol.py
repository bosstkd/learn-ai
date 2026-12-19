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
  l'exception (relus chez l'apprenant) gardent leur sens ; ses arguments simples passent par valeur.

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


SPECIAL_TAGS = ("j", "x", "m")


def from_wire(value, resolve, depth=0, special=None):
    """Forme du protocole -> VRAIS objets de ce processus ; ["r", n] => `resolve(n)` ; tags "j", "x", "m" =>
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


class Channel:
    """Côté JUGE : envoi d'un message (json du juge), réception d'un message relu par le json du juge. Une ligne
    illisible est ignorée (au plus MAX_SKIPPED_LINES de suite) ; tube fermé ou ligne trop longue => LearnerGone."""

    def __init__(self, read_fd, write_fd):
        self.reader = LineReader(read_fd)
        self.write_fd = write_fd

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
        for _ in range(MAX_SKIPPED_LINES):
            message = parse_message(self.raw_line())
            if message is not None:
                if message[0] == "gone":
                    raise LearnerGone("the program stopped")
                return message
        raise LearnerGone("the program sent an invalid answer")


class JudgeLink:
    """Côté JUGE : appels au processus apprenant (arguments simples par valeur, références par numéro, fonctions du
    test exportées), réponses relues en VRAIS objets du juge ou exceptions reconstruites (miroirs), rappels servis."""

    def __init__(self, channel, builtins_dict, modules=None):
        self.channel, self.builtins = channel, builtins_dict
        self.modules = modules if modules is not None else (lambda name: None)
        self.exports, self.export_ids = [], {}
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
        raise TypeError("Only plain values (numbers, strings, lists, dictionaries...) or functions can be passed "
                        "to your code.")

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
        if kind is self.module_type:
            name = value.__dict__.get("__name__")
            return ["m", [name if type(name) is str else "", self.number(value)]]
        if isinstance(value, type) and issubclass(value, BaseException):
            chain, native = exception_chain(value, self.builtins, self.number)
            return ["x", [chain, native]]
        return ["r", self.number(value)]

    def resolve(self, number):
        if number >= len(self.refs):
            raise WireError("unknown reference")
        return self.refs[number]

    def special(self, tag, body):
        if tag == "j" and type(body) is int and 0 <= body < MAX_REFERENCES:
            return JudgeProxy(body, self)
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
        if self.depth >= MAX_NESTING:
            raise RecursionError("Too many nested calls between your code and the tests.")
        self.send(["callback", number, [self.dump(arg) for arg in args],
                   [[key, self.dump(value)] for key, value in kwargs.items()]])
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
