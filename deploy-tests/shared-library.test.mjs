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

  test('backend : dépendance de TEST dans un profil inactif avec -Dmaven.test.skip=true (image Docker)', () => {
    const pom = withoutComments(read('backend/pom.xml'))
    assert.doesNotMatch(pom, /build-helper/)
    assert.doesNotMatch(pom, /src\/shared/)
    const profile = pom.match(/<profile>([\s\S]*?)<\/profile>/)
    assert.ok(profile, 'profil language-tests')
    assert.match(profile[1], /<name>!maven\.test\.skip<\/name>/)
    assert.match(profile[1], DEPENDENCY)
    assert.match(profile[1], /<scope>test<\/scope>/)
    const dockerfile = read('backend/Dockerfile')
    assert.match(dockerfile, /mvn -B -q -Dmaven\.test\.skip=true dependency:go-offline/)
    assert.match(dockerfile, /mvn -B -q -Dmaven\.test\.skip=true package/)
    assert.doesNotMatch(dockerfile, /-DskipTests/)
    assert.match(read('scripts/e2e.sh'), /-Dmaven\.test\.skip=true package/)
  })

  test('story #100 : agrégateur racine, construite DANS LE RÉACTEUR de ses consommateurs (aucun mvn install préalable)', () => {
    const root = withoutComments(read('pom.xml'))
    assert.match(root, /<packaging>pom<\/packaging>/)
    const modules = [...root.matchAll(/<module>([^<]+)<\/module>/g)].map((m) => m[1])
    assert.deepEqual(modules, ['prose-markdown', 'backend', 'content-check'])
    assert.doesNotMatch(root, /<parent>/, 'simple agrégateur : chaque projet garde son parent')
    for (const consumer of ['backend/pom.xml', 'content-check/pom.xml']) {
      assert.doesNotMatch(withoutComments(read(consumer)), /<parent>\s*<groupId>com\.learnai/)
    }
    const verify = read('devpilot-verify.sh')
    assert.doesNotMatch(verify, /^[^#\n]*mvn[^\n]*install/m)
    assert.match(verify, /\(cd "\$ROOT" && mvn -B -q -pl prose-markdown,backend verify\)/)
    assert.match(verify, /\(cd "\$ROOT" && mvn -B -q -pl content-check -am verify\)/)
    const ci = read('.github/workflows/ci.yml')
    assert.doesNotMatch(ci, /mvn -B install/)
    assert.match(ci, /run: mvn -B -pl prose-markdown,backend verify/)
    assert.match(ci, /run: mvn -B -pl content-check -am verify/)
    const realMongo = read('scripts/real-mongo-tests.sh')
    assert.doesNotMatch(realMongo, /mvn[^\n]*install/i)
    assert.match(realMongo, /-f "\$ROOT\/pom\.xml" -pl backend -am test/)
  })
})
