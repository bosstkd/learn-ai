// Story #155 : tests DANS les images (RUN_TESTS=true) sans dette :
// (1) tests vrai MongoDB exécutés dans l'image backend (étape real-mongo-tests-true, mongod de l'image MongoDB) ;
// (2) image web construite avec la RACINE comme contexte : les tests Vitest qui lisent les cours du backend y tournent ;
// (3) construction réelle (scripts/image-tests-build.sh, job CI image-tests) : preuve de chaque étape exigée.
// Sans Docker : contextes et étapes simulés (lib/docker-context.mjs), docker remplacé par un double.
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { existsSync, mkdtempSync, writeFileSync, chmodSync, rmSync, readFileSync, readdirSync, mkdirSync } from 'node:fs'
import { spawnSync } from 'node:child_process'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'
import { loadCompose } from './lib/compose.mjs'
import {
  builtStages, copiesOf, filesForSource, inContext, parseDockerfile, parseDockerignore, repositoryFiles
} from './lib/docker-context.mjs'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (path) => readFileSync(join(ROOT, path), 'utf8')
const COMPOSE_FILES = ['docker-compose.yml', 'docker-compose.devpilot.yml']

/** Services construits d'un fichier compose : { service, context, dockerfile, args }. */
function builds(file, env = {}) {
  const { config } = loadCompose(join(ROOT, file), env)
  return Object.entries(config.services).filter(([, s]) => s.build).map(([service, s]) => ({
    service,
    context: s.build.context,
    dockerfile: join(s.build.context, s.build.dockerfile ?? 'Dockerfile'),
    args: Object.fromEntries(Object.entries(s.build.args ?? {}).map(([k, v]) => [k, String(v)]))
  }))
}

describe('simulation du .dockerignore (règles de moby/patternmatcher)', () => {
  test('liste blanche : « * » puis exceptions, règle sur un dossier parent, dernière règle gagnante', () => {
    const rules = parseDockerignore('# c\n*\n!backend/src\n!frontend\nfrontend/node_modules\n!frontend/node_modules/keep\n')
    assert.ok(inContext(rules, 'backend/src/main/A.java'))
    assert.ok(!inContext(rules, 'backend/target/app.jar'))
    assert.ok(!inContext(rules, 'README.md'))
    assert.ok(inContext(rules, 'frontend/src/main.js'))
    assert.ok(!inContext(rules, 'frontend/node_modules/vue/index.js'))
    assert.ok(inContext(rules, 'frontend/node_modules/keep/x'))
    const globs = parseDockerignore('**/*.log\nsrc/?.tmp\n')
    assert.ok(!inContext(globs, 'a/b/c.log'))
    assert.ok(!inContext(globs, 'src/a.tmp'))
    assert.ok(inContext(globs, 'src/ab.tmp'))
  })
})

describe('contexte de construction de chaque image (deux fichiers compose)', () => {
  for (const file of COMPOSE_FILES) {
    for (const { service, context, dockerfile, args } of builds(file, { RUN_TESTS: 'true' })) {
      test(`${file} ${service} : toute source COPY des étapes construites est envoyée (RUN_TESTS true et false)`, () => {
        const ignoreFile = join(ROOT, context, '.dockerignore')
        const rules = parseDockerignore(existsSync(ignoreFile) ? readFileSync(ignoreFile, 'utf8') : '')
        const files = repositoryFiles(ROOT, context)
        const parsed = parseDockerfile(read(dockerfile))
        for (const runTests of ['true', 'false']) {
          const { stages } = builtStages(parsed, { ...args, RUN_TESTS: runTests })
          for (const stage of parsed.stages.filter((s) => stages.includes(s.name))) {
            for (const copy of copiesOf(stage).filter((c) => !c.from)) {
              for (const source of copy.sources) {
                assert.ok(filesForSource(files, rules, source).length > 0,
                  `${dockerfile} (${stage.name}, RUN_TESTS=${runTests}) : ${source} absent du contexte ${context}`)
              }
            }
          }
        }
      })
    }
  }

  test('contexte racine : dépendances, résultats de compilation, caches et dépôt git jamais envoyés', () => {
    const rules = parseDockerignore(read('.dockerignore'))
    for (const path of ['frontend/node_modules/vue/package.json', 'frontend/dist/index.html', 'frontend/coverage/x',
      'frontend/tests-browser/__captures__/a.png', 'backend/target/app.jar', 'prose-markdown/target/x.jar',
      'content-check/pom.xml', '.cache/mongodb/x.tgz', '.git/HEAD', '.env', 'e2e/package.json', 'docs/README.md',
      'deploy-tests/node_modules/yaml/x.js', 'review-sheets/a.md']) {
      assert.ok(!inContext(rules, path), path)
    }
    for (const path of ['frontend/package.json', 'frontend/src/main.js', 'frontend/tests/markdown.test.js',
      'frontend/nginx/locations.conf', 'backend/src/main/resources/courses/python-basics.md',
      'backend/src/main/resources/design-tokens.json', 'scripts/real-mongo-tests.sh', 'scripts/course-review.py']) {
      assert.ok(inContext(rules, path), path)
    }
  })
})

describe('dette 1 : tests vrai MongoDB DANS l\'image backend (RUN_TESTS=true)', () => {
  const dockerfile = parseDockerfile(read('backend/Dockerfile'))

  test('RUN_TESTS=false : étape vrai MongoDB ni construite ni téléchargée ; true : construite avec mongo:4.4 par défaut', () => {
    const off = builtStages(dockerfile, { RUN_TESTS: 'false' })
    assert.ok(!off.stages.includes('real-mongo-tests-true'))
    assert.ok(!off.images.some((i) => i.startsWith('mongo')), off.images.join(','))
    const on = builtStages(dockerfile, { RUN_TESTS: 'true' })
    assert.ok(on.stages.includes('real-mongo-tests-true') && on.stages.includes('build'))
    assert.ok(on.images.includes('mongo:4.4'), 'fonctionne sans AVX')
    assert.ok(builtStages(dockerfile, { RUN_TESTS: 'true', REAL_MONGO_IMAGE: 'mongo:7' }).images.includes('mongo:7'))
    assert.equal(dockerfile.args.RUN_TESTS, 'false')
  })

  test('le jar de l\'image vient de l\'étape de tests choisie (aucune image sans tests vrai MongoDB réussis)', () => {
    const final = dockerfile.stages.at(-1)
    const jar = copiesOf(final).find((c) => c.sources.some((s) => s.endsWith('.jar')))
    assert.equal(jar.from, 'tested')
    const tested = dockerfile.stages.find((s) => s.name === 'tested')
    assert.equal(tested.base, 'real-mongo-tests-${RUN_TESTS}')
    assert.equal(dockerfile.stages.find((s) => s.name === 'real-mongo-tests-false').base, 'build')
  })

  test('étape vrai MongoDB : JDK, Maven et dépôt Maven de l\'étape build, même lanceur qu\'en CI, rapports exigés', () => {
    const stage = dockerfile.stages.find((s) => s.name === 'real-mongo-tests-true')
    assert.equal(stage.base, '${REAL_MONGO_IMAGE}')
    const copied = copiesOf(stage).map((c) => `${c.from}:${c.sources.join(',')}`)
    for (const path of ['/opt/java/openjdk', '/usr/share/maven', '/root/.m2', '/build']) {
      assert.ok(copied.includes(`build:${path}`), path)
    }
    const run = stage.instructions.filter((i) => i.instruction === 'RUN').map((i) => i.line).join('\n')
    assert.match(run, /if \[ "\$RUN_TESTS" = "true" \]/)
    assert.match(run, /MONGOD="\$\(command -v mongod\)" REAL_MONGO_MAVEN_PROJECT=backend/)
    assert.match(run, /bash \/build\/scripts\/real-mongo-tests\.sh/)
    assert.match(run, /ls \/build\/backend\/target\/surefire-reports\/TEST-\*Real\*\.xml/)
    // l'étape build copie le lanceur à cet endroit
    const build = dockerfile.stages.find((s) => s.name === 'build')
    assert.ok(copiesOf(build).some((c) => c.sources[0] === 'scripts/real-mongo-tests.sh'
      && c.dest === 'scripts/real-mongo-tests.sh'))
    // le lanceur refuse tout test ignoré (serveur non détecté)
    assert.match(read('scripts/real-mongo-tests.sh'), /skipped="\[1-9\]/)
  })

  test('toutes les classes de tests vrai MongoDB sont sélectionnées par le lanceur et activées par LEARNAI_TEST_MONGO', () => {
    const files = repositoryFiles(ROOT, 'backend/src/test/java').filter((f) => f.endsWith('Test.java'))
    const real = files.filter((f) => read(join('backend/src/test/java', f)).includes('RealMongo#available'))
    assert.ok(real.length >= 9, `${real.length} classes`)
    for (const f of real) {
      const name = f.split('/').at(-1).replace('.java', '')
      assert.ok(/^Real.*IntegrationTest$|RealMongoIntegrationTest$/.test(name), `${name} hors du motif -Dtest`)
    }
    assert.match(read('backend/src/test/java/com/learnai/support/RealMongo.java'), /return EXTERNAL != null \|\|/)
  })

  test('compose : serveur des tests de l\'image = image du service mongo (MONGO_IMAGE)', () => {
    for (const file of COMPOSE_FILES) {
      const backend = (env) => builds(file, env).find((b) => b.service === 'backend').args
      assert.equal(backend({}).REAL_MONGO_IMAGE, 'mongo:4.4', file)
      assert.equal(backend({ MONGO_IMAGE: 'mongo:7' }).REAL_MONGO_IMAGE, 'mongo:7', file)
    }
  })
})

describe('dette 2 : image web au contexte racine, aucun test Vitest sauté', () => {
  const dockerfile = parseDockerfile(read('frontend/Dockerfile'))

  test('compose : contexte = racine, Dockerfile frontend/Dockerfile ; plus de .dockerignore propre au front', () => {
    for (const file of COMPOSE_FILES) {
      const web = builds(file).find((b) => b.service === 'web')
      assert.equal(web.context, '.', file)
      assert.equal(web.dockerfile, 'frontend/Dockerfile', file)
    }
    assert.throws(() => read('frontend/.dockerignore'))
  })

  test('les fichiers du backend lus par les tests du front sont copiés à la même place relative', () => {
    const build = dockerfile.stages.find((s) => s.name === 'build')
    const workdir = build.instructions.find((i) => i.instruction === 'WORKDIR').rest[0]
    assert.equal(workdir, '/build/frontend')
    // chemins backend/src/main/resources/<x> cités par les tests et scripts du front
    const sources = ['tests', 'scripts'].flatMap((d) => readdirSync(join(ROOT, 'frontend', d), { recursive: true })
      .filter((f) => /\.(m?js)$/.test(f)).map((f) => read(join('frontend', d, f))))
    const cited = new Set(sources.flatMap((text) => [...text.matchAll(
      /backend['/, ]+src['/, ]+main['/, ]+resources['/, ]+([\w.-]+)/g)].map((m) => `backend/src/main/resources/${m[1]}`)))
    assert.deepEqual([...cited].sort(), ['backend/src/main/resources/courses', 'backend/src/main/resources/design-tokens.json'])
    const copies = copiesOf(build)
    for (const path of cited) {
      assert.ok(copies.some((c) => c.sources[0] === path && c.dest === `/build/${path}`), path)
    }
    // copiés AVANT l'étape de tests
    const lines = build.instructions.map((i) => i.line)
    const testRun = lines.findIndex((l) => l.includes('npm test'))
    assert.ok(lines.findIndex((l) => l.includes('backend/src/main/resources/courses')) < testRun)
  })

  test('plus aucun saut « dans l\'image » : variable LEARNAI_TESTS_IN_IMAGE retirée des tests et du Dockerfile', () => {
    assert.doesNotMatch(read('frontend/Dockerfile'), /LEARNAI_TESTS_IN_IMAGE/)
    for (const f of ['frontend/tests/markdown.test.js', 'frontend/tests/designTokens.test.js']) {
      assert.doesNotMatch(read(f), /LEARNAI_TESTS_IN_IMAGE|skipIf\(!COURSES|runIf\(shared/, f)
    }
    assert.match(read('frontend/Dockerfile'), /echo "RUN_TESTS=true : tests Vitest avant le build" && npm test;/)
  })

  test('l\'image web embarque la configuration Nginx depuis frontend/nginx et dist depuis /build/frontend', () => {
    const text = read('frontend/Dockerfile')
    assert.match(text, /COPY frontend\/nginx\/locations\.conf frontend\/nginx\/http\.conf frontend\/nginx\/https\.conf \/etc\/nginx\/learnai\//)
    assert.match(text, /COPY --from=build \/build\/frontend\/dist \/usr\/share\/nginx\/html/)
  })
})

describe('dette 3 : construction Docker réelle (scripts/image-tests-build.sh)', () => {
  const LOG_OK = [
    "RUN_TESTS=true : tests Java avant l'empaquetage", 'real-mongo-tests: OK',
    'RUN_TESTS=true : 10 classes de tests vrai MongoDB exécutées',
    'RUN_TESTS=true : tests Vitest avant le build', ' Tests  1500 passed (1500)', 'RUN_TESTS=true : tests du bac à sable'
  ]

  function withDocker(buildOutput, fn, { buildFails = false } = {}) {
    const dir = mkdtempSync(join(tmpdir(), 'learnai-image-tests-'))
    try {
      const bin = join(dir, 'bin')
      mkdirSync(bin)
      const calls = join(dir, 'calls')
      const out = join(dir, 'out')
      writeFileSync(out, buildOutput.join('\n') + '\n')
      writeFileSync(join(bin, 'docker'), `#!/usr/bin/env bash
echo "RUN_TESTS=$RUN_TESTS MONGO_IMAGE=$MONGO_IMAGE docker $*" >> '${calls}'
case "$*" in
  "compose -f "*" build "*) cat '${out}'; ${buildFails ? 'exit 1' : 'exit 0'} ;;
  info|"compose version") exit 0 ;;
esac
exit 0
`)
      chmodSync(join(bin, 'docker'), 0o755)
      const run = (env = {}, args = []) => spawnSync('bash', [join(ROOT, 'scripts/image-tests-build.sh'), ...args], {
        encoding: 'utf8',
        env: { PATH: `${bin}:/usr/bin:/bin`, IMAGE_TESTS_LOG: join(dir, 'build.log'), CPUINFO: join(dir, 'none'), ...env }
      })
      fn({ run, calls: () => readFileSync(calls, 'utf8'), dir })
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  }

  test('construit les 3 images SANS cache avec RUN_TESTS=true et le MongoDB de la machine, puis exige les preuves', () =>
    withDocker(LOG_OK, ({ run, calls }) => {
      const r = run()
      assert.equal(r.status, 0, r.stderr + r.stdout)
      assert.match(calls(), /RUN_TESTS=true MONGO_IMAGE=mongo:4\.4 docker compose -f docker-compose\.devpilot\.yml build --no-cache --progress=plain backend web sandbox/)
      assert.match(r.stdout, /OK : images construites/)
      const avx = run({ MONGO_IMAGE: 'mongo:7' })
      assert.equal(avx.status, 0)
      assert.match(calls(), /MONGO_IMAGE=mongo:7 docker compose/)
    }))

  for (const [missing, why] of [
    ['real-mongo-tests: OK', /tests vrai MongoDB réussis/],
    ['RUN_TESTS=true : tests Vitest avant le build', /web : tests Vitest/],
    ["RUN_TESTS=true : tests Java avant l'empaquetage", /backend : tests Java/]
  ]) {
    test(`preuve absente (« ${missing} », ex. étape en cache ou sautée) => échec qui la nomme`, () =>
      withDocker(LOG_OK.filter((l) => l !== missing), ({ run }) => {
        const r = run()
        assert.notEqual(r.status, 0)
        assert.match(r.stderr, why)
      }))
  }

  test('tests Vitest sautés dans l\'image ou étape vrai MongoDB non exécutée => échec', () => {
    withDocker([...LOG_OK, ' Tests  1496 passed | 4 skipped (1500)'], ({ run }) => {
      const r = run()
      assert.notEqual(r.status, 0)
      assert.match(r.stderr, /tests Vitest ont été sautés/)
    })
    withDocker([...LOG_OK, 'RUN_TESTS=false : tests vrai MongoDB non exécutés'], ({ run }) => {
      assert.match(run().stderr, /étape vrai MongoDB sautée/)
    })
  })

  test('construction en échec => code non nul et fin du journal affichée', () =>
    withDocker(['FAIL ExamIntegrationTest'], ({ run }) => {
      const r = run()
      assert.notEqual(r.status, 0)
      assert.match(r.stderr, /FAIL ExamIntegrationTest/)
      assert.match(r.stderr, /construction échouée/)
    }, { buildFails: true }))

  test('--supported : faux sans docker ; services limitables', () => {
    const r = spawnSync('/bin/bash', [join(ROOT, 'scripts/image-tests-build.sh'), '--supported'], {
      encoding: 'utf8', env: { PATH: '/usr/bin:/bin', DOCKER: 'learnai-docker-absent' }
    })
    assert.notEqual(r.status, 0)
    assert.match(r.stderr, /docker introuvable/)
    withDocker(LOG_OK.filter((l) => !l.includes('bac à sable')), ({ run, calls }) => {
      assert.equal(run({ IMAGE_TESTS_SERVICES: 'backend web' }).status, 0)
      assert.match(calls(), /build --no-cache --progress=plain backend web$/m)
    })
  })

  test('CI (job image-tests, matrice 4.4/7) et devpilot-verify (IMAGE_TESTS=1) lancent la construction réelle', () => {
    const { jobs } = loadCompose(join(ROOT, '.github/workflows/ci.yml')).config
    const job = jobs['image-tests']
    assert.ok(job.needs.includes('backend') && job.needs.includes('frontend'))
    assert.deepEqual(job.strategy.matrix.mongo, ['mongo:4.4', 'mongo:7'])
    assert.ok(job.steps.some((s) => s.run === 'bash scripts/image-tests-build.sh'))
    const verify = read('devpilot-verify.sh')
    assert.match(verify, /case "\$\{IMAGE_TESTS:-0\}" in/)
    assert.match(verify, /bash "\$ROOT\/scripts\/image-tests-build\.sh"/)
  })
})
