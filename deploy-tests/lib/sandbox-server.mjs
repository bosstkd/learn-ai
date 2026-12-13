// Story #156 : VRAI serveur du bac à sable (sandbox/sandbox_server.py) lancé localement sur une file temporaire,
// pour exécuter scripts/sandbox-smoke-checks.sh sans Docker (mêmes contrôles que le démarrage Docker réel).
import { spawn, spawnSync } from 'node:child_process'
import { existsSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, dirname } from 'node:path'
import { fileURLToPath } from 'node:url'

export const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..')
export const SERVER = join(ROOT, 'sandbox', 'sandbox_server.py')
export const CHECKS = join(ROOT, 'scripts', 'sandbox-smoke-checks.sh')

/** Raison de sauter (python3 absent), sinon false. */
export function missingPython() {
  return spawnSync('python3', ['--version']).status === 0 ? false : 'python3 absent'
}

/** Isolation Landlock disponible sur ce noyau ? (exécution d'essai du vrai harnais) */
export function landlockAvailable() {
  const r = spawnSync('python3', ['-I', '-c',
    `import sys; sys.path.insert(0, ${JSON.stringify(join(ROOT, 'sandbox'))}); import sandbox_server; print(sandbox_server.probe_isolation())`],
  { encoding: 'utf8', timeout: 30000 })
  return r.status === 0 && r.stdout.trim().startsWith('landlock')
}

/** Démarre le serveur ; renvoie {queue, stop()} une fois le premier battement écrit. */
export async function startSandbox(isolation = 'auto') {
  const queue = mkdtempSync(join(tmpdir(), 'learnai-sandbox-queue-'))
  const child = spawn('python3', ['-I', SERVER, '--dir', queue, '--isolation', isolation, '--workers', '2'],
    { stdio: ['ignore', 'pipe', 'pipe'] })
  let output = ''
  child.stdout.on('data', (d) => { output += d })
  child.stderr.on('data', (d) => { output += d })
  const deadline = Date.now() + 20000
  while (!existsSync(join(queue, 'heartbeat'))) {
    if (child.exitCode !== null || Date.now() > deadline) {
      child.kill('SIGKILL')
      rmSync(queue, { recursive: true, force: true })
      throw new Error(`le bac à sable n'a pas démarré : ${output}`)
    }
    await new Promise((resolve) => setTimeout(resolve, 50))
  }
  return {
    queue,
    output: () => output,
    async stop() {
      child.kill('SIGTERM')
      await new Promise((resolve) => (child.exitCode !== null ? resolve() : child.once('exit', resolve)))
      rmSync(queue, { recursive: true, force: true })
    }
  }
}

/** uid du processus courant (celui du serveur lancé). */
export function currentUid() {
  return String(process.getuid())
}
