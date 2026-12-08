// Lisibilité de la roadmap dans un VRAI navigateur (story #53) : à 375 px (mobile) et 1280 px (ordinateur),
// la page complète (App + RoadmapView, API bouchonnée) affiche les six modules du parcours AI Engineer dans
// l'ordre, un statut par module (verrouillé, disponible, en cours, validé), le pourcentage global, sans
// débordement horizontal ni texte coupé ou recouvert. Avec CAPTURES (scripts/browser-tests.sh --captures),
// enregistre roadmap-375.png et roadmap-1280.png.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { page } from '@vitest/browser/context'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory } from 'vue-router'
import { createPinia, setActivePinia } from 'pinia'
import App from '../src/App.vue'
import { createAppRouter } from '../src/router'
import '../src/style.css'
import { jsonResponse, loginAs, sampleRoadmaps } from '../tests/helpers'

const WIDTHS = [375, 1280]
const CAPTURES = import.meta.env.VITE_CAPTURES || ''
const STATUSES = { python: 'VALIDATED', mathematics: 'IN_PROGRESS', 'machine-learning': 'AVAILABLE', 'deep-learning': 'LOCKED', llm: 'LOCKED', mlops: 'LOCKED' }
const TITLES = ['Python', 'Mathematics for AI', 'Machine Learning', 'Deep Learning', 'Large Language Models', 'MLOps and Deployment']

/** Roadmap AI Engineer réaliste : six modules, titres et résumés longs, un statut de chaque sorte. */
function aiEngineerRoadmap() {
  const ids = Object.keys(STATUSES)
  const steps = ids.map((id, i) => {
    const status = STATUSES[id]
    const courseStatus = status === 'IN_PROGRESS' ? ['VALIDATED', 'IN_PROGRESS', 'AVAILABLE'] : [status, status, status]
    const courses = courseStatus.map((s, j) => ({
      id: `${id}-${j + 1}`, order: j + 1, title: `${TITLES[i]}: an unusually long course title number ${j + 1}`,
      summary: 'A summary long enough to wrap on a narrow phone screen without pushing anything out of view.',
      durationMinutes: 95, status: s, validatedByPlacement: false
    }))
    const validated = courses.filter((c) => c.status === 'VALIDATED').length
    return {
      id, order: i + 1, title: TITLES[i], description: `Everything you need to master ${TITLES[i].toLowerCase()} as an AI engineer.`,
      status, progress: { validatedCourses: validated, totalCourses: 3, percent: Math.floor((validated * 100) / 3) }, courses,
      prerequisites: i === 0 ? [] : [{ stepId: ids[i - 1], title: TITLES[i - 1], validated: STATUSES[ids[i - 1]] === 'VALIDATED' }],
      missingPrerequisites: status === 'LOCKED' ? [{ stepId: ids[i - 1], stepTitle: TITLES[i - 1], courseId: `${ids[i - 1]}-1`, courseTitle: 'A course' }] : []
    }
  })
  return {
    id: 'ai-engineer', title: 'AI Engineer Roadmap', description: 'From Python to production AI.',
    progress: { validatedCourses: 4, totalCourses: 18, percent: 22 }, steps, placementSkippedAt: '2026-12-01T10:00:00Z'
  }
}

let wrapper
beforeEach(() => {
  localStorage.clear()
  vi.stubGlobal('fetch', vi.fn((url) => jsonResponse(200, String(url).endsWith('/roadmaps') ? sampleRoadmaps() : aiEngineerRoadmap())))
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  vi.unstubAllGlobals()
  document.body.innerHTML = ''
})

async function openRoadmap(width) {
  await page.viewport(width, 900)
  loginAs()
  // Comme tests/helpers.js mountAt, mais attaché au document : la mise en page est réellement calculée.
  const pinia = createPinia()
  setActivePinia(pinia)
  const router = createAppRouter(createMemoryHistory(), pinia)
  router.push('/roadmap')
  await router.isReady()
  const holder = document.createElement('div')
  document.body.appendChild(holder)
  wrapper = mount(App, { global: { plugins: [pinia, router] }, attachTo: holder })
  await flushPromises()
  return holder
}

/** Le texte de l'élément tient dans sa boîte (pas de coupure par overflow). */
function notClipped(el) {
  expect(el.scrollWidth).toBeLessThanOrEqual(el.clientWidth + 1)
}

function within(inner, outer) {
  const a = inner.getBoundingClientRect()
  const b = outer.getBoundingClientRect()
  expect(a.left).toBeGreaterThanOrEqual(b.left - 1)
  expect(a.right).toBeLessThanOrEqual(b.right + 1)
}

describe.each(WIDTHS)('roadmap layout at %i px', (width) => {
  it('shows the six modules in order, top to bottom, each with its status', async () => {
    const root = await openRoadmap(width)
    const steps = [...root.querySelectorAll('[data-test="steps"] > li')]
    expect(steps.map((s) => s.querySelector('[data-test="step-title"]').textContent)).toEqual(TITLES.map((t, i) => `Step ${i + 1} · ${t}`))
    expect(steps.map((s) => s.dataset.status)).toEqual(Object.values(STATUSES))
    const tops = steps.map((s) => s.getBoundingClientRect().top)
    tops.slice(1).forEach((top, i) => expect(top).toBeGreaterThan(tops[i]))
    expect(steps.map((s) => s.querySelector('[data-test="step-status"]').textContent.trim()))
      .toEqual(['Validated', 'In progress', 'Available', 'Locked', 'Locked', 'Locked'])
  })

  it('shows the overall percentage with a bar of the matching width', async () => {
    const root = await openRoadmap(width)
    expect(root.querySelector('[data-test="progress-percent"]').textContent).toBe('22%')
    const bar = root.querySelector('[data-test="overall-progress"] [role="progressbar"]').getBoundingClientRect()
    const fill = root.querySelector('[data-test="overall-progress"] .ui-progress-fill').getBoundingClientRect()
    expect(bar.width).toBeGreaterThan(0)
    expect(fill.width / bar.width).toBeCloseTo(0.22, 1)
  })

  it('never overflows the screen horizontally, nor clips or overlaps a title, a badge or a course', async () => {
    const root = await openRoadmap(width)
    expect(document.documentElement.scrollWidth).toBeLessThanOrEqual(window.innerWidth)
    for (const step of root.querySelectorAll('[data-test="steps"] > li')) {
      const body = step.querySelector('.step-body')
      expect(body.getBoundingClientRect().right).toBeLessThanOrEqual(window.innerWidth)
      const title = step.querySelector('[data-test="step-title"]')
      const badge = step.querySelector('[data-test="step-status"]')
      within(title, body)
      within(badge, body)
      notClipped(title)
      notClipped(badge)
      const t = title.getBoundingClientRect()
      const b = badge.getBoundingClientRect()
      expect(t.right <= b.left || b.top >= t.bottom || t.top >= b.bottom).toBe(true)
      expect(b.width).toBeGreaterThan(0)
      for (const course of step.querySelectorAll('.course')) {
        within(course, body)
        const text = course.querySelector('.course-text').getBoundingClientRect()
        const meta = course.querySelector('.course-meta').getBoundingClientRect()
        expect(text.width).toBeGreaterThan(width < 600 ? 150 : 300)
        expect(text.right <= meta.left + 1 || meta.top >= text.bottom - 1).toBe(true)
        notClipped(course.querySelector('[data-test="course-status"]'))
      }
    }
    if (CAPTURES) {
      // seule la partie visible de la fenêtre est peinte : une capture du haut, une des modules verrouillés
      await page.screenshot({ path: `${CAPTURES}/roadmap-${width}.png` })
      root.querySelector('[data-test="step-deep-learning"]').scrollIntoView()
      await page.screenshot({ path: `${CAPTURES}/roadmap-locked-${width}.png` })
    }
  })

  it('keeps the module text at a readable size', async () => {
    const root = await openRoadmap(width)
    for (const selector of ['[data-test="step-description"]', '.course-title', '[data-test="step-status"]']) {
      const size = parseFloat(getComputedStyle(root.querySelector(selector)).fontSize)
      expect(size).toBeGreaterThanOrEqual(12)
    }
  })
})
