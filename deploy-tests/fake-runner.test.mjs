// Service d'exécution de la pile e2e LOCALE (e2e/fake-runner.py) : chaque réponse annonce « Connection: close ».
// Sans cet en-tête, le client HTTP du JDK (backend) garde en réserve une connexion que le serveur HTTP/1.0 a déjà
// fermée et la requête POST suivante échoue au hasard (« header parser received no bytes » => service indisponible),
// ce qui rendait instable le test e2e exercise-run.spec.mjs.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { spawn, spawnSync } from 'node:child_process'
import { createServer } from 'node:net'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..')
const missingPython = spawnSync('python3', ['--version']).status !== 0 && 'python3 absent'

function freePort() {
  return new Promise((resolve) => {
    const server = createServer().listen(0, '127.0.0.1', () => {
      const { port } = server.address()
      server.close(() => resolve(port))
    })
  })
}

async function waitFor(url) {
  for (let i = 0; i < 100; i++) {
    try { return await fetch(url) } catch { await new Promise((r) => setTimeout(r, 100)) }
  }
  throw new Error(`${url} injoignable`)
}

test('e2e/fake-runner.py ferme explicitement chaque connexion (santé, exécution, refus)', { skip: missingPython }, async () => {
  const [port, control] = [await freePort(), await freePort()]
  const child = spawn('python3', [join(ROOT, 'e2e', 'fake-runner.py'), '--port', String(port), '--control-port', String(control)],
    { stdio: 'ignore' })
  try {
    const base = `http://127.0.0.1:${port}/api/`
    const health = await waitFor(base + 'health')
    assert.equal(health.status, 200)
    assert.equal(health.headers.get('connection'), 'close')
    const run = await fetch(base + 'runs', { method: 'POST', body: JSON.stringify({ code: "print('ok')" }) })
    assert.equal(run.status, 200)
    assert.equal(run.headers.get('connection'), 'close')
    const body = await run.json()
    assert.equal(body.status, 'OK')
    assert.equal(body.stdout, 'ok\n')
    const refused = await fetch(base + 'runs', { method: 'POST', body: JSON.stringify({ code: 1 }) })
    assert.equal(refused.status, 400)
    assert.equal(refused.headers.get('connection'), 'close')
  } finally {
    child.kill()
  }
})
