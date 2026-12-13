// Story #157 : temps ACTIF d'un écran sans mesure serveur (quiz hebdomadaire, quiz mixte, glossaire, exercice de
// code) : même minuteur que la lecture (onglet visible + interaction depuis moins de STUDY_IDLE_MS), déclaré
// toutes les 60 s, au départ de la page et au démontage, par la file de renvoi.
import { onBeforeUnmount, onMounted } from 'vue'
import { createStudyTimer } from '../studyTimer'
import { reportActivityTime } from '../studyTimeReporter'

export const ACTIVITY_FLUSH_MS = 60_000

/**
 * @param {'WEEKLY_QUIZ'|'REVIEW_QUIZ'|'GLOSSARY'|'CODE_EXERCISE'} activity
 * @param {{report?: Function}} [options] envoi (tests)
 */
export function useActivityStudyTime(activity, { report = reportActivityTime } = {}) {
  const timer = createStudyTimer({
    send: (name, _section, seconds, options) => { report(name, seconds, options) }
  })
  let interval = null
  const onActivity = () => timer.touch()
  const onVisibility = () => timer.setVisible(document.visibilityState !== 'hidden')
  const onPageHide = () => timer.flush({ keepalive: true })

  onMounted(() => {
    timer.start(activity, 0)
    window.addEventListener('keydown', onActivity)
    window.addEventListener('pointerdown', onActivity)
    window.addEventListener('scroll', onActivity, { passive: true })
    window.addEventListener('pagehide', onPageHide)
    document.addEventListener('visibilitychange', onVisibility)
    interval = setInterval(() => timer.flush(), ACTIVITY_FLUSH_MS)
  })
  onBeforeUnmount(() => {
    window.removeEventListener('keydown', onActivity)
    window.removeEventListener('pointerdown', onActivity)
    window.removeEventListener('scroll', onActivity)
    window.removeEventListener('pagehide', onPageHide)
    document.removeEventListener('visibilitychange', onVisibility)
    clearInterval(interval)
    timer.stop({ keepalive: true })
  })
  return timer
}
