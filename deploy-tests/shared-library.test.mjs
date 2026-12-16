// Bibliothèque partagée prose-markdown (story #98) : content-check et le backend dépendent de l'ARTEFACT
// com.learnai:learn-ai-prose-markdown, jamais d'un chemin de sources d'un autre projet (plus de build-helper).
import { test, describe } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const read = (file) => readFileSync(join(ROOT, file), 'utf8')
const withoutComments = (xml) => xml.replace(/<!--[\s\S]*?-->/g, '')
const DEPENDENCY = /<groupId>com\.learnai<\/groupId>\s*<artifactId>learn-ai-prose-markdown<\/artifactId>\s*<version>1\.0\.0<\/version>/

describe('prose-markdown : bibliothèque autonome', () => {
  test('projet Maven sans dépendance hors test, source et test présents, plus de dossier backend/src/shared', () => {
    const pom = withoutComments(read('prose-markdown/pom.xml'))
    assert.match(pom, /<artifactId>learn-ai-prose-markdown<\/artifactId>\s*<version>1\.0\.0<\/version>/)
    const scopes = [...pom.matchAll(/<dependency>([\s\S]*?)<\/dependency>/g)].map((m) => m[1])
    assert.ok(scopes.length > 0)
    for (const dep of scopes) assert.match(dep, /<scope>test<\/scope>/, 'aucune dépendance d\'exécution')
    assert.ok(existsSync(join(ROOT, 'prose-markdown/src/main/java/com/learnai/markdown/ProseMarkdown.java')))
    assert.ok(existsSync(join(ROOT, 'prose-markdown/src/test/java/com/learnai/markdown/ProseMarkdownTest.java')))
    assert.ok(!existsSync(join(ROOT, 'backend/src/shared')))
  })

  test('content-check se compile sans le dossier backend : dépendance sur l\'artefact, aucune source ajoutée', () => {
    const pom = withoutComments(read('content-check/pom.xml'))
    assert.match(pom, DEPENDENCY)
    assert.doesNotMatch(pom, /build-helper/)
    assert.doesNotMatch(pom, /<source>/)
    assert.doesNotMatch(pom, /\.\.\/backend\/src\/(shared|main\/java)/)
  })

  test('story #115 : backend : dépendance d\'EXÉCUTION (contrôle d\'anglais en ligne), construite par l\'image Docker', () => {
    const pom = withoutComments(read('backend/pom.xml'))
    assert.doesNotMatch(pom, /build-helper/)
    assert.doesNotMatch(pom, /src\/shared/)
    assert.doesNotMatch(pom, /<profile>/, 'plus de profil language-tests')
    const dependency = pom.match(/<dependency>\s*<groupId>com\.learnai<\/groupId>[\s\S]*?<\/dependency>/)
    assert.ok(dependency, 'dépendance prose-markdown')
    assert.match(dependency[0], DEPENDENCY)
    assert.doesNotMatch(dependency[0], /<scope>/, 'portée compile (dans le jar livré)')
    assert.ok(existsSync(join(ROOT, 'backend/src/main/java/com/learnai/course/EnglishText.java')))
    assert.ok(!existsSync(join(ROOT, 'backend/src/test/java/com/learnai/course/EnglishText.java')))
    // image : contexte = racine, bibliothèque installée dans l'étape de construction AVANT le backend
    const dockerfile = read('backend/Dockerfile')
    const lib = dockerfile.indexOf('mvn -B -q -f prose-markdown/pom.xml -Dmaven.test.skip=true install')
    const backend = dockerfile.indexOf('mvn -B -q -f backend/pom.xml -Dmaven.test.skip=true package')
    assert.ok(lib > 0 && backend > lib, 'prose-markdown puis backend')
    assert.match(dockerfile, /COPY prose-markdown\/src prose-markdown\/src/)
    assert.match(dockerfile, /mvn -B -q -f backend\/pom\.xml -Dmaven\.test\.skip=true dependency:go-offline/)
    assert.match(dockerfile, /COPY --from=tested \/build\/backend\/target\/learn-ai-backend-\*\.jar/)
    assert.doesNotMatch(dockerfile, /-DskipTests/)
    // liste blanche du contexte racine : la bibliothèque, le backend, (story #153) les fichiers lus par ses tests et
    // (story #155) le lanceur des tests vrai MongoDB et l'interface (contexte commun avec l'image web)
    const ignore = read('.dockerignore').split('\n').filter((l) => l && !l.startsWith('#'))
    assert.deepEqual(ignore, ['*', '!prose-markdown/pom.xml', '!prose-markdown/src', '!backend/pom.xml', '!backend/src',
      '!scripts/course-review.py', '!scripts/real-mongo-tests.sh', '!frontend', 'frontend/node_modules', 'frontend/dist',
      'frontend/coverage', 'frontend/tests-browser/__captures__'])
    assert.ok(!existsSync(join(ROOT, 'backend/.dockerignore')), 'ignoré avec un contexte racine')
    // test local : réacteur racine (bibliothèque + backend), tests non compilés
    assert.match(read('scripts/e2e.sh'), /\(cd "\$ROOT" && "\$MVN" -B -q -pl backend -am -Dmaven\.test\.skip=true package\)/)
  })

  test('story #100 : agrégateur racine, construite DANS LE RÉACTEUR de ses consommateurs (aucun mvn install préalable)', () => {
    const root = withoutComments(read('pom.xml'))
    assert.match(root, /<packaging>pom<\/packaging>/)
    const modules = [...root.matchAll(/<module>([^<]+)<\/module>/g)].map((m) => m[1])
    assert.deepEqual(modules, ['prose-markdown', 'backend', 'content-check', 'runner-service'])
    assert.doesNotMatch(root, /<parent>/, 'simple agrégateur : chaque projet garde son parent')
    for (const consumer of ['backend/pom.xml', 'content-check/pom.xml']) {
      assert.doesNotMatch(withoutComments(read(consumer)), /<parent>\s*<groupId>com\.learnai/)
    }
    const verify = read('devpilot-verify.sh')
    assert.doesNotMatch(verify, /^[^#\n]*mvn[^\n]*install/m)
    assert.match(verify, /\(cd "\$ROOT" && mvn -B -q -pl prose-markdown,backend,runner-service verify\)/)
    assert.match(verify, /\(cd "\$ROOT" && mvn -B -q -pl content-check -am verify\)/)
    const ci = read('.github/workflows/ci.yml')
    assert.doesNotMatch(ci, /mvn -B install/)
    assert.match(ci, /run: mvn -B -pl prose-markdown,backend verify/)
    assert.match(ci, /run: mvn -B -pl content-check -am verify/)
    const realMongo = read('scripts/real-mongo-tests.sh')
    assert.doesNotMatch(realMongo, /mvn[^\n]*install/i)
    assert.match(realMongo, /reactor\) project=\(-f "\$ROOT\/pom\.xml" -pl backend -am\) ;;/)
    assert.match(realMongo, /"\$MVN" -B -q "\$\{project\[@\]\}" test/)
  })
})
