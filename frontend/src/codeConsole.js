// Story #250 : calculs PURS de la console d'exécution d'un exercice (CodeConsole.vue, CodeExercise.vue).

/** Taille maximale du code envoyé au bouton « Run » : 20 Ko en UTF-8 (même règle que le serveur). */
export const MAX_RUN_CODE_BYTES = 20000

const encoder = new TextEncoder()

/** Taille du texte en octets UTF-8 (un emoji compte 4 octets). */
export function utf8Length(text) {
  return encoder.encode(text ?? '').length
}

/**
 * Raison de refuser l'envoi AVANT tout appel (null = envoi possible) : 'empty' (rien ou des blancs) ou 'tooLarge'.
 */
export function runCodeProblem(code) {
  if (!code || !code.trim()) return 'empty'
  if (utf8Length(code) > MAX_RUN_CODE_BYTES) return 'tooLarge'
  return null
}

/** Statuts du service rendus comme une exécution menée à son terme mais en échec (le code est en cause). */
const CODE_FAILURES = ['SYNTAX_ERROR', 'RUNTIME_ERROR']
/** Statuts où une limite du service a arrêté ou raccourci le programme. */
const LIMITS = ['TIMEOUT', 'MEMORY_LIMIT', 'OUTPUT_TRUNCATED']

/**
 * État affiché par la console : 'idle' (rien lancé), 'running', 'ok', 'error' (erreur Python), 'limit' (délai,
 * mémoire, sortie tronquée), 'unavailable' (service occupé ou arrêté), 'refused' (autre refus : limite d'exécutions…).
 */
export function consoleState({ running = false, result = null, failure = null } = {}) {
  if (running) return 'running'
  if (failure) {
    return ['CODE_RUNNER_UNAVAILABLE', 'CODE_RUNNER_BUSY'].includes(failure.code) || failure.status === 0
      ? 'unavailable' : 'refused'
  }
  if (!result) return 'idle'
  if (CODE_FAILURES.includes(result.status)) return 'error'
  if (LIMITS.includes(result.status)) return 'limit'
  return 'ok'
}

/** Onglet ouvert après une exécution : la sortie d'erreur si le programme a échoué ou n'a rien affiché d'autre. */
export function defaultTab(result) {
  if (!result) return 'stdout'
  if (CODE_FAILURES.includes(result.status)) return 'stderr'
  if (!result.stdout && result.stderr) return 'stderr'
  return 'stdout'
}
