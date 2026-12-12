// Story #159 : PRÉCHAUFFAGE des fichiers de tests lourds. Le premier test d'un fichier payait seul le chargement à
// froid (transformation Vite) des écrans paresseux, de leurs catalogues de textes et du rendu Markdown (cœur de
// highlight.js, langages) : ~2 s sur une machine calme, plus que le délai d'un test (5 s par défaut) sur une machine
// saturée. Ce chargement est fait une fois dans un `beforeAll` à délai large (WARM_UP_TIMEOUT_MS) : les tests ne
// mesurent plus que leur propre travail. Vérifié par tests/warmUp.test.js (fichiers lourds, configuration).
import { createPinia } from 'pinia'
import { createMemoryHistory } from 'vue-router'
import { createAppRouter } from '../src/router'
import { prepareMarkdown } from '../src/markdown'

/** Délai du préchauffage (hook beforeAll) : chargement à froid d'écrans entiers sur une machine saturée. */
export const WARM_UP_TIMEOUT_MS = 60_000

/** Fichiers de tests qui DOIVENT se préchauffer (premier test le plus lent mesuré). */
export const HEAVY_TEST_FILES = ['tests/CourseView.test.js', 'tests/AdminContentView.test.js']

/** Charge les composants paresseux des routes `paths` ; renvoie le nombre de modules chargés. Route inconnue => erreur. */
export async function loadRouteModules(paths) {
  const router = createAppRouter(createMemoryHistory(), createPinia())
  let loaded = 0
  for (const path of paths) {
    const { matched } = router.resolve(path)
    if (matched.length === 0 || matched.some((record) => record.path.includes(':pathMatch'))) {
      throw new Error(`warmUp: no route for ${path}`)
    }
    for (const record of matched) {
      for (const component of Object.values(record.components ?? {})) {
        if (typeof component === 'function') {
          await component()
          loaded++
        }
      }
    }
  }
  return loaded
}

/**
 * Préchauffe : écrans des routes `routes`, rendu Markdown de `markdown` (KaTeX/langages chargés à la demande) et
 * modules supplémentaires `modules` (fonctions d'import). Renvoie le nombre de modules d'écran chargés.
 */
export async function warmUp({ routes = [], markdown = [], modules = [] } = {}) {
  const loaded = await loadRouteModules(routes)
  for (const source of markdown) await prepareMarkdown(source)
  for (const load of modules) await load()
  return loaded + modules.length
}
