// Contrôle technique des exemples de code des cours (scripts/check-code-blocks.py) : syntaxe Python, shell et JSON
// vérifiée sans exécution ; contre-exemple volontaire annoté `invalid` ; vrais cours valides ; story #97 : un exemple
// python suivi d'un bloc output est exécuté et sa sortie comparée ; story #105 : tous les autres blocs python sont
// exécutés (sans erreur attendue), à la suite des blocs précédents si besoin, extraits annotés `fragment`.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, writeFileSync, rmSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const SCRIPT = join(ROOT, 'scripts', 'check-code-blocks.py')
const fence = '```'

function check(files) {
  const dir = mkdtempSync(join(tmpdir(), 'learnai-code-blocks-'))
  try {
    for (const [name, text] of Object.entries(files)) writeFileSync(join(dir, name), text)
    return spawnSync('python3', ['-I', SCRIPT, dir], { encoding: 'utf8' })
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

const block = (info, code) => `${fence}${info}\n${code}\n${fence}\n`

describe('scripts/check-code-blocks.py', () => {
  test('les exemples des vrais cours sont syntaxiquement valides', () => {
    const result = spawnSync('python3', ['-I', SCRIPT], { encoding: 'utf8' })
    assert.equal(result.status, 0, result.stdout + result.stderr)
    assert.match(result.stdout, /(\d{2,}) bloc\(s\) de code vérifié\(s\).*0 erreur/)
  })

  test('du code valide passe ; texte brut et langages inconnus ne sont pas vérifiés', () => {
    const result = check({
      'ok.md': '# C\n\n## S\n\n' + block('python difficulty=hard', 'def f(x):\n    return [i for i in x]') +
        block('json', '{"a": [1, 2]}') + block('text', 'def (((') + block('', 'output (((') +
        block('sql', 'SELEC broken')
    })
    assert.equal(result.status, 0, result.stdout)
    assert.match(result.stdout, /2 bloc\(s\) de code vérifié\(s\), 3 non vérifiable\(s\), 0 erreur/)
  })

  test('une erreur de syntaxe Python, JSON ou shell fait échouer le contrôle avec sa position', () => {
    const result = check({
      'bad.md': '## S\n\n' + block('python', 'def f(:\n    pass') + '\nText.\n\n' + block('json', '{"a": }') +
        block('bash', 'if true; then echo')
    })
    assert.equal(result.status, 1)
    assert.match(result.stdout, /ERREUR bad\.md:3 \(python\) line 1/)
    assert.match(result.stdout, /ERREUR bad\.md:10 \(json\)/)
    assert.match(result.stdout, /ERREUR bad\.md:\d+ \(bash\)/)
  })

  test('un contre-exemple volontaire se déclare `invalid` ; une annotation inutile est refusée', () => {
    assert.equal(check({ 'c.md': block('python invalid', 'print "Python 2"') }).status, 0)
    const result = check({ 'c.md': block('python invalid', 'print("Python 3")') })
    assert.equal(result.status, 1)
    assert.match(result.stdout, /marked `invalid` but parses/)
  })

  test('un bloc imbriqué dans une clôture plus longue ou ~~~ reste un seul bloc', () => {
    const result = check({ 'n.md': '~~~python\nx = 1\n```\nnot closed by backticks\n~~~\n' })
    assert.equal(result.status, 1, 'la ligne non Python fait partie du bloc ~~~')
    assert.equal(check({ 'n.md': '~~~python\nx = 1\n~~~\n' }).status, 0)
  })

  test('un exemple python suivi d\'un bloc output est exécuté et sa sortie doit être celle montrée', () => {
    const good = check({ 'r.md': block('python', 'for i in range(2):\n    print(f"epoch {i}")') + '\n' +
      block('output', 'epoch 0\nepoch 1  \n') })
    assert.equal(good.status, 0, good.stdout)
    assert.match(good.stdout, /1 exemple\(s\) exécuté\(s\)/)

    const wrong = check({ 'r.md': block('python', 'print(round(87 / 100, 1))') + block('output', '0.87') })
    assert.equal(wrong.status, 1)
    assert.match(wrong.stdout, /ERREUR r\.md:1 \(python\) prints '0\.9' but the output block shows '0\.87'/)

    const crash = check({ 'r.md': block('python', 'print(1 / 0)') + block('output', 'inf') })
    assert.equal(crash.status, 1)
    assert.match(crash.stdout, /fails when run: ZeroDivisionError/)
  })

  test('norun, prose entre les blocs, module tiers absent : pas d\'exécution', () => {
    const result = check({
      'r.md': block('python norun', 'import random\nprint(random.random())') + block('output', '0.42') +
        block('python', 'print(1)') + '\nThe result:\n\n' + block('output', '2') +
        block('python', 'import learnai_missing_package\nprint(1)') + block('output', '1')
    })
    assert.equal(result.status, 0, result.stdout)
    assert.match(result.stdout, /0 exemple\(s\) exécuté\(s\).*1 non exécutable\(s\) ici/)
    // Un nom absent d'un module de la bibliothèque standard reste une erreur.
    const typo = check({ 'r.md': block('python', 'from json import lods\nprint(1)') + block('output', '1') })
    assert.equal(typo.status, 1)
    assert.match(typo.stdout, /fails when run: ImportError/)
  })

  test('les vrais cours ont des exemples exécutés', () => {
    const result = spawnSync('python3', ['-I', SCRIPT], { encoding: 'utf8' })
    assert.match(result.stdout, /([5-9]|\d{2,}) exemple\(s\) exécuté\(s\)/)
    // Story #105 : les autres exemples python aussi (bibliothèque standard au moins), aucun en échec.
    const smoke = result.stdout.match(/(\d+) autre\(s\) exemple\(s\) python exécuté\(s\) sans erreur.*, (\d+) en échec/)
    assert.ok(smoke, result.stdout)
    assert.ok(Number(smoke[1]) >= 20, result.stdout)
    assert.equal(smoke[2], '0')
  })

  test('story #105 : un exemple sans bloc output est exécuté et ne doit pas échouer', () => {
    const ok = check({ 'r.md': block('python', 'total = sum([1, 2])\nassert total == 3') })
    assert.equal(ok.status, 0, ok.stdout)
    assert.match(ok.stdout, /1 autre\(s\) exemple\(s\) python exécuté\(s\) sans erreur \(dont 0 à la suite/)

    const crash = check({ 'r.md': '## S\n\n' + block('python', 'ratio = 1 / 0') })
    assert.equal(crash.status, 1)
    assert.match(crash.stdout, /ERREUR r\.md:3 \(python\) fails when run: ZeroDivisionError/)
    // input() ne bloque pas : entrée vide
    assert.equal(check({ 'r.md': block('python', 'name = input()') }).status, 1)
  })

  test('story #105 : un bloc qui reprend les précédents est rejoué à leur suite ; un extrait se déclare `fragment`', () => {
    const continued = check({ 'r.md': block('python', 'values = [3, 1, 2]') + '\nThen:\n\n' +
      block('python', 'print(sorted(values))') })
    assert.equal(continued.status, 0, continued.stdout)
    assert.match(continued.stdout, /2 autre\(s\) exemple\(s\) python exécuté\(s\) sans erreur \(dont 1 à la suite/)

    const extract = block('python', 'score = model.predict(x)')
    const undeclared = check({ 'r.md': extract })
    assert.equal(undeclared.status, 1)
    assert.match(undeclared.stdout, /NameError: name 'model' is not defined \(an extract that relies on code not shown: mark it `fragment`/)
    const declared = check({ 'r.md': block('python fragment', 'score = model.predict(x)') })
    assert.equal(declared.status, 0, declared.stdout)
    assert.match(declared.stdout, /1 extrait\(s\) `fragment`/)
    // un extrait déclaré ne sert pas de contexte aux blocs suivants
    assert.equal(check({ 'r.md': block('python fragment', 'y = model') + block('python', 'print(y)') }).status, 1)

    const useless = check({ 'r.md': block('python fragment', 'print(1)') })
    assert.equal(useless.status, 1)
    assert.match(useless.stdout, /marked `fragment` but runs: remove the annotation/)
    // une autre erreur reste une erreur, même annoté
    assert.equal(check({ 'r.md': block('python fragment', 'int("x")') }).status, 1)
  })

  test('story #105 : module tiers absent ou norun : pas une erreur', () => {
    const result = check({ 'r.md': block('python', 'import learnai_missing_package\nlearnai_missing_package.run()') +
      block('python norun', 'raise SystemExit(3)') })
    assert.equal(result.status, 0, result.stdout)
    assert.match(result.stdout, /0 extrait\(s\) `fragment`, 1 non exécutable\(s\) ici, 0 en échec/)
  })
})
