// Story #63 : tableau de bord des compétences (temps de la semaine, score moyen par module) et mesure du temps
// passé par section.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { jsonResponse, loginAs, mountAt, sampleDashboard } from './helpers'
import { setLocale } from '../src/i18n'
import { dayBars, durationParts, scoreWidth } from '../src/studyCharts'
import { createStudyTimer, MAX_REPORT_SECONDS, STUDY_IDLE_MS } from '../src/studyTimer'
import { reportStudyTime } from '../src/services/api'

describe('studyCharts', () => {
  it('splits a duration into hours and minutes', () => {
    expect(durationParts(5400)).toEqual({ hours: 1, minutes: 30, totalMinutes: 90, seconds: 5400 })
    expect(durationParts(59)).toEqual({ hours: 0, minutes: 0, totalMinutes: 0, seconds: 59 })
    expect(durationParts(undefined).seconds).toBe(0)
    expect(durationParts(-5).seconds).toBe(0)
  })

  it('scales the day bars to the busiest day and keeps a non-empty day visible', () => {
    const bars = dayBars([{ day: 'a', seconds: 0 }, { day: 'b', seconds: 3600 }, { day: 'c', seconds: 1800 }, { day: 'd', seconds: 10 }])
    expect(bars.map(b => b.percent)).toEqual([0, 100, 50, 2])
    expect(dayBars([{ day: 'a', seconds: 0 }]).map(b => b.percent)).toEqual([0])
    expect(dayBars(undefined)).toEqual([])
  })

  it('gives a module without attempts an empty bar', () => {
    expect(scoreWidth(null)).toBe(0)
    expect(scoreWidth(67)).toBe(67)
    expect(scoreWidth(140)).toBe(100)
  })
})

describe('studyTimer', () => {
  function timer() {
    let clock = 0
    const sent = []
    const t = createStudyTimer({ send: (...args) => sent.push(args), now: () => clock })
    return { t, sent, advance: ms => { clock += ms } }
  }

  it('reports the active time of a section when the learner moves on', () => {
    const { t, sent, advance } = timer()
    t.start('python-basics', 1)
    advance(30_000)
    t.touch()
    advance(20_000)
    t.start('python-basics', 2)
    expect(sent).toEqual([['python-basics', 1, 50, undefined]])
    advance(10_000)
    t.stop({ keepalive: true })
    expect(sent[1]).toEqual(['python-basics', 2, 10, { keepalive: true }])
  })

  it('stops counting after the idle delay and while the tab is hidden', () => {
    const { t, sent, advance } = timer()
    t.start('c', 1)
    advance(STUDY_IDLE_MS + 600_000) // page laissée ouverte
    expect(t.pendingSeconds()).toBe(STUDY_IDLE_MS / 1000)
    t.flush()
    t.setVisible(false)
    advance(60_000)
    t.setVisible(true)
    advance(5_000)
    t.flush()
    expect(sent.map(s => s[2])).toEqual([STUDY_IDLE_MS / 1000, 5])
  })

  it('never reports less than a second nor more than the server cap', () => {
    const { t, sent, advance } = timer()
    t.start('c', 1)
    advance(400)
    expect(t.flush()).toBe(0)
    const long = createStudyTimer({ send: (...a) => sent.push(a), now: () => 0, idleMs: 10_000_000 })
    let now = 0
    const custom = createStudyTimer({ send: (...a) => sent.push(a), now: () => now, idleMs: 10_000_000 })
    custom.start('c', 3)
    now = 1_000_000
    expect(custom.flush()).toBe(MAX_REPORT_SECONDS)
    expect(long.flush()).toBe(0) // aucune section
  })

  it('reports the time through the API', async () => {
    const fetchMock = vi.fn(() => jsonResponse(200, { courseId: 'python-basics', section: 2, creditedSeconds: 42 }))
    vi.stubGlobal('fetch', fetchMock)
    await reportStudyTime('python-basics', 2, 42, { keepalive: true })
    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/progress/python-basics/time')
    expect(options.method).toBe('POST')
    expect(options.keepalive).toBe(true)
    expect(JSON.parse(options.body)).toEqual({ section: 2, seconds: 42 })
    vi.unstubAllGlobals()
  })
})

describe('DashboardView skills', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  async function open(dashboard = sampleDashboard()) {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, dashboard))
    const { wrapper } = await mountAt('/dashboard')
    await flushPromises()
    return wrapper
  }

  it('shows the learning time of the week with one bar per day', async () => {
    const wrapper = await open()
    expect(wrapper.get('[data-test="dashboard-study-total"]').text()).toBe('1 h 30 min')
    const days = wrapper.findAll('[data-test^="study-day-"]')
    expect(days).toHaveLength(7)
    expect(days[6].attributes('data-seconds')).toBe('3600')
    expect(wrapper.get('[data-test="study-bar-6"]').attributes('style')).toContain('height: 100%')
    expect(wrapper.get('[data-test="study-bar-4"]').attributes('style')).toContain('height: 33%')
    expect(wrapper.get('[data-test="study-bar-0"]').attributes('style')).toContain('height: 0%')
    expect(wrapper.get('[data-test="study-source-READING"]').text()).toBe('Lessons: 50 min')
    expect(wrapper.get('[data-test="study-source-EXAM"]').text()).toBe('Exams: 10 min')
    expect(wrapper.get('[data-test="study-source-REVIEW"]').text()).toBe('Flashcard reviews: 30 min')
    expect(wrapper.get('[data-test="dashboard-study-chart"]').attributes('aria-label')).toBe('Learning time per day')
  })

  it('shows the average score of each module with its validated courses', async () => {
    const wrapper = await open()
    expect(wrapper.get('[data-test="module-score-value-python"]').text()).toBe('73%')
    expect(wrapper.get('[data-test="module-score-bar-python"]').attributes('style')).toContain('width: 73%')
    expect(wrapper.get('[data-test="module-courses-python"]').text()).toBe('2/4 courses validated · 3 attempts')
    expect(wrapper.get('[data-test="module-score-value-mathematics"]').text()).toBe('No exam yet')
    expect(wrapper.get('[data-test="module-score-bar-mathematics"]').attributes('style')).toContain('width: 0%')
    // story #152 : jauge = progressbar nommée par le module, valeur en texte ; badge de compétence icône + texte
    const gauge = wrapper.get('[data-test="module-score-gauge-python"]')
    expect(gauge.attributes('role')).toBe('progressbar')
    expect(gauge.attributes('aria-valuetext')).toBe('73%')
    expect(wrapper.get(`#${gauge.attributes('aria-labelledby')}`).text()).toBe('Python')
    expect(wrapper.get('[data-test="module-score-gauge-mathematics"]').attributes('aria-valuetext')).toBe('No exam yet')
    const python = wrapper.get('[data-test="module-badge-python"]')
    expect(python.text()).toBe('In progress')
    expect(python.find('[data-icon="play"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="module-badge-mathematics"]').text()).toBe('Locked')
    expect(wrapper.get('[data-test="module-badge-mathematics"]').find('[data-icon="lock"]').exists()).toBe(true)
    // Cours et modules validés sur le total (critère 1) toujours affichés
    expect(wrapper.get('[data-test="dashboard-courses-count"]').text()).toBe('2 / 5')
    expect(wrapper.get('[data-test="dashboard-modules-count"]').text()).toBe('1 / 6')
  })

  it('formats short and empty weeks', async () => {
    const empty = sampleDashboard()
    empty.studyTime = { ...empty.studyTime, totalSeconds: 30, bySource: { READING: 30, EXAM: 0, REVIEW: 0 } }
    const wrapper = await open(empty)
    expect(wrapper.get('[data-test="dashboard-study-total"]').text()).toBe('Less than 1 min')
    expect(wrapper.get('[data-test="study-source-EXAM"]').text()).toBe('Exams: 0 min')
  })

  it('shows the time of quizzes, glossary and code exercises only when some was spent (story #157)', async () => {
    const withActivities = sampleDashboard()
    withActivities.studyTime = {
      ...withActivities.studyTime,
      bySource: { READING: 60, EXAM: 0, REVIEW: 0, QUIZ: 600, GLOSSARY: 0, PRACTICE: 1200 }
    }
    const wrapper = await open(withActivities)
    expect(wrapper.get('[data-test="study-source-QUIZ"]').text()).toBe('Quizzes: 10 min')
    expect(wrapper.get('[data-test="study-source-PRACTICE"]').text()).toBe('Code exercises: 20 min')
    expect(wrapper.find('[data-test="study-source-GLOSSARY"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="dashboard-study-rule"]').text()).toContain('quizzes')
  })

  it('is translated into French', async () => {
    setLocale('fr')
    const wrapper = await open()
    expect(wrapper.get('[data-test="dashboard-module-scores"]').text()).toContain('Score moyen par module')
    expect(wrapper.get('[data-test="module-courses-python"]').text()).toBe('2/4 cours validés · 3 tentatives')
    expect(wrapper.get('[data-test="module-score-value-python"]').text().replace(/\s/g, ' ')).toBe('73 %')
    expect(wrapper.get('[data-test="study-source-READING"]').text()).toBe('Leçons : 50 min')
    // story #152 : badges et jauges en français
    expect(wrapper.get('[data-test="module-badge-python"]').text()).toBe('En cours')
    expect(wrapper.get('[data-test="module-score-gauge-mathematics"]').attributes('aria-valuetext')).toBe('Aucun examen')
    expect(wrapper.get('[data-test="dashboard-courses-gauge"]').attributes('aria-valuetext').replace(/\s/g, ' ')).toBe('2 cours validés sur 5, 40 %')
  })

  it('hides both cards when an older server does not send them', async () => {
    const old = sampleDashboard()
    delete old.moduleScores
    delete old.studyTime
    const wrapper = await open(old)
    expect(wrapper.find('[data-test="dashboard-study-time"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="dashboard-module-scores"]').exists()).toBe(false)
  })
})
