import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { loginAs, jsonResponse, mountAt, sampleCourse, sampleRecall, sampleRecallResult, sampleRoadmap, sampleRoadmaps, settle } from './helpers'
import { WARM_UP_TIMEOUT_MS, warmUp } from './warmUp'


/**
 * Serveur simulé : le cours (sections déjà lues = course.readSections), l'enregistrement de la section ouverte
 * (PUT /api/progress/{id} {section}, story #25), qui renvoie les sections lues cumulées et commence un cours
 * disponible, et la roadmap (rechargée quand le cours vient d'être commencé).
 */
function serveCourse(fetchMock, course = sampleCourse(), recall = null) {
  const read = new Set(course.readSections ?? [])
  let status = course.status
  fetchMock.mockImplementation((url, options = {}) => {
    // Question de rappel de fin de section (story #56) : aucune par défaut (404).
    if (/\/recall(\/skip)?$/.test(url)) {
      return recall ? recall(url, options) : jsonResponse(404, { message: 'No recall question for this section.', errors: {} })
    }
    if (/\/api\/progress\//.test(url)) {
      const section = JSON.parse(options.body).section
      read.add(section)
      const started = status === 'AVAILABLE'
      if (started) status = 'IN_PROGRESS'
      return jsonResponse(200, {
        courseId: course.id, status, started, lastSection: section, readSections: [...read].sort(),
        totalSections: course.sections.length, allSectionsRead: read.size === course.sections.length
      })
    }
    if (url.startsWith('/api/roadmap')) return jsonResponse(200, sampleRoadmap())
    return jsonResponse(200, course)
  })
}

const progressCalls = (fetchMock) => fetchMock.mock.calls
  .filter(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time'))
  .map(([url, options]) => [url, options.method, JSON.parse(options.body).section])

async function openCourse(path = '/courses/python-basics') {
  const mounted = await mountAt(path)
  await flushPromises()
  return mounted
}

describe('CourseView', () => {
  // story #159 : écran, textes, Markdown et glossaire chargés à froid UNE fois, hors du délai du premier test
  beforeAll(() => warmUp({
    routes: ['/courses/python-basics', '/courses/python-basics/takeaways', '/courses/python-basics/exam'],
    markdown: sampleCourse().sections.map((s) => s.markdown)
  }), WARM_UP_TIMEOUT_MS)

  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  // Story #60 : termes du glossaire du cours (réponse du cours) mis en évidence dans la section et ses points clés ;
  // survol => infobulle avec la définition anglaise.
  it('highlights the glossary terms of the course and explains them on hover', async () => {
    loginAs()
    const glossary = [
      { id: 'language', term: 'language', englishForms: ['language'], frenchTerm: 'langage', definition: 'A notation for programs.' },
      { id: 'indentation', term: 'indentation', englishForms: ['indentation'], frenchTerm: 'indentation', definition: 'Leading spaces of a line.' }
    ]
    serveCourse(fetchMock, sampleCourse({ glossary }))
    const { wrapper } = await openCourse()
    await vi.waitFor(() => expect(wrapper.find('[data-test="glossary-mark-language"]').exists()).toBe(true))
    expect(wrapper.get('[data-test="markdown"] [data-test="glossary-mark-language"]').text()).toBe('language')
    expect(wrapper.get('[data-test="key-takeaways"] [data-test="glossary-mark-indentation"]').text()).toBe('Indentation')
    expect(wrapper.get('[data-test="section-title"]').find('.glossary-mark').exists()).toBe(false)
    await wrapper.get('[data-test="glossary-mark-language"]').trigger('mouseover')
    expect(wrapper.get('[data-test="glossary-tooltip-definition"]').text()).toBe('A notation for programs.')
    expect(wrapper.get('[data-test="glossary-tooltip-add-language"]').exists()).toBe(true)
    wrapper.unmount()
  })

  it('loads the course with the session cookie', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse()))
    await openCourse()

    const [url, options] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/courses/python-basics')
    expect(options.credentials).toBe('same-origin')
  })

  // Story #126 : chaque section affichée porte l'identifiant de l'onglet ; quitter la page (démontage, fermeture)
  // dit au serveur que l'onglet n'affiche plus de section (rappel « livre fermé »).
  it('identifies its tab when a section is shown, and tells the server when the tab leaves the course', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper } = await openCourse()
    const put = fetchMock.mock.calls.find(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time'))
    const tab = put[1].headers['X-View-Id']
    expect(tab).toMatch(/^[A-Za-z0-9_-]{8,64}$/)

    const leaves = () => fetchMock.mock.calls.filter(([url, options]) => url === '/api/courses/python-basics/view'
      && options.method === 'DELETE')
    expect(leaves()).toHaveLength(0)
    // (des pages montées par d'autres tests du fichier écoutent aussi pagehide : on compte au moins un départ)
    window.dispatchEvent(new Event('pagehide'))
    await flushPromises()
    expect(leaves().length).toBeGreaterThanOrEqual(1)
    expect(leaves()[0][1].headers['X-View-Id']).toBe(tab)
    expect(leaves()[0][1].keepalive).toBe(true)

    const afterPageHide = leaves().length
    wrapper.unmount()
    await flushPromises()
    expect(leaves()).toHaveLength(afterPageHide + 1)
  })

  // Story #138 : un onglet fermé sans signal de départ ne doit pas compter « ouvert » une heure : tant que la page
  // est ouverte, elle envoie un battement (section affichée) toutes les minutes ; plus rien après le départ.
  it('reports the active time spent on each section (story #63)', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval', 'Date'] })
    try {
      loginAs()
      serveCourse(fetchMock)
      const { router, wrapper } = await openCourse('/courses/python-basics?section=1')
      const reports = () => fetchMock.mock.calls.filter(([url]) => url === '/api/progress/python-basics/time')
        .map(([, o]) => ({ ...JSON.parse(o.body), keepalive: o.keepalive }))
      window.dispatchEvent(new Event('keydown'))
      vi.advanceTimersByTime(60_000) // battement : la minute lue est déclarée
      await flushPromises()
      expect(reports()).toEqual([{ section: 1, seconds: 60, keepalive: false }])
      vi.advanceTimersByTime(15_000)
      await router.push('/courses/python-basics?section=2') // changement de section : sa tranche part
      await flushPromises()
      expect(reports()[1]).toEqual({ section: 1, seconds: 15, keepalive: false })
      vi.advanceTimersByTime(5_000)
      wrapper.unmount() // départ : dernière tranche, keepalive
      expect(reports()[2]).toEqual({ section: 2, seconds: 5, keepalive: true })
    } finally {
      vi.useRealTimers()
    }
  })

  it('sends a heartbeat for the shown section every minute while the course is open, and stops after leaving', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] })
    try {
      loginAs()
      serveCourse(fetchMock)
      const { wrapper } = await openCourse('/courses/python-basics?section=2')
      const beats = () => fetchMock.mock.calls.filter(([url, options]) => url === '/api/courses/python-basics/view'
        && options.method === 'PUT')
      expect(beats()).toHaveLength(0)
      const tab = fetchMock.mock.calls.find(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time'))[1].headers['X-View-Id']

      vi.advanceTimersByTime(60_000)
      await flushPromises()
      expect(beats()).toHaveLength(1)
      expect(JSON.parse(beats()[0][1].body)).toEqual({ section: 2 })
      expect(beats()[0][1].headers['X-View-Id']).toBe(tab)

      // Page revenue du cache de navigation : redéclarée tout de suite ; un simple pageshow ne compte pas.
      // (des pages montées par d'autres tests du fichier écoutent aussi pageshow : on compte au moins un envoi)
      window.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: false }))
      await flushPromises()
      expect(beats()).toHaveLength(1)
      window.dispatchEvent(Object.assign(new Event('pageshow'), { persisted: true }))
      await flushPromises()
      expect(beats().length).toBeGreaterThanOrEqual(2)

      const beforeLeaving = beats().length
      wrapper.unmount()
      vi.advanceTimersByTime(180_000)
      await flushPromises()
      expect(beats()).toHaveLength(beforeLeaving)
    } finally {
      vi.useRealTimers()
    }
  })

  it('offers a way back to the exam correction when opened from it (story #27)', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper } = await openCourse('/courses/python-basics?section=2&from=exam')

    const back = wrapper.get('[data-test="back-to-correction"]')
    expect(back.text()).toBe('← Back to my exam correction')
    expect(back.attributes('href')).toBe('/courses/python-basics/exam?correction=1')
  })

  it('offers no way back to a correction when the course is opened normally', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper } = await openCourse()

    expect(wrapper.find('[data-test="back-to-correction"]').exists()).toBe(false)
  })

  it('says when a course still awaits a review by a human expert', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse({ review: { kind: 'AI_ASSISTED', reviewedAt: '2026-12-03' } })))
    let { wrapper } = await openCourse()
    expect(wrapper.get('[data-test="course-review-notice"]').text()).toContain('a review by a human expert is still pending')
    wrapper.unmount()

    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse({ review: { kind: 'NOT_REVIEWED', reviewedAt: null } })))
    ;({ wrapper } = await openCourse())
    expect(wrapper.get('[data-test="course-review-notice"]').text()).toContain('has not been reviewed yet')
    wrapper.unmount()

    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse({ review: { kind: 'HUMAN', reviewedAt: '2026-12-03' } })))
    ;({ wrapper } = await openCourse())
    expect(wrapper.find('[data-test="course-review-notice"]').exists()).toBe(false)
  })

  it('shows the estimated duration in the header', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse({ durationMinutes: 75 })))
    const { wrapper } = await openCourse()

    const header = wrapper.get('[data-test="course-header"]')
    expect(header.get('[data-test="course-heading"]').text()).toBe('Python Basics')
    expect(header.get('[data-test="course-duration"]').text()).toContain('Estimated duration: 1 h 15 min')
    // Durée détaillée : lecture, pratique des exemples et examen.
    expect(header.get('[data-test="course-duration-breakdown"]').text()).toBe('(6 min reading · 2 min practice · 4 min exam)')
    expect(header.get('[data-test="course-reading"]').text()).toBe('3 sections')
    expect(header.text()).toContain('Python')
  })

  it('renders the first section as Markdown with highlighted code', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse()))
    const { wrapper } = await openCourse()

    const section = wrapper.get('[data-test="course-section"]')
    expect(section.get('[data-test="section-title"]').text()).toBe('Why Python')
    expect(section.get('[data-test="section-position"]').text()).toBe('Section 1 of 3 · 2 min read')
    expect(section.get('[data-test="markdown"] strong').text()).toBe('the')
    await vi.waitFor(() => expect(section.find('pre.hljs code.language-python .hljs-built_in').exists()).toBe(true))
  })

  it('lets the learner copy a code example in one click (story #37)', async () => {
    loginAs()
    const writeText = vi.fn().mockResolvedValue(undefined)
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    serveCourse(fetchMock)
    const { wrapper } = await openCourse()

    const block = await vi.waitFor(() => {
      const found = wrapper.find('[data-test="course-section"] [data-test="code-block"]')
      expect(found.exists()).toBe(true)
      return found
    })
    const copy = block.get('[data-test="code-copy"]')
    expect(copy.text()).toBe('Copy')
    await copy.trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenCalledWith('print("hi")\n')
    expect(block.get('[data-test="code-copy-status"]').text()).toBe('Copied!')
  })

  it('ends each section with its key takeaways box (story #26)', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper } = await openCourse()

    const box = () => wrapper.get('[data-test="course-section"] [data-test="key-takeaways"]')
    expect(box().get('h3').text()).toBe('Key takeaways')
    expect(box().attributes('aria-labelledby')).toBe('takeaways-1')
    expect(box().findAll('li').map((li) => li.text())).toEqual(['Python is the glue of AI.', 'Run code with python file.py.', 'Indentation is syntax.'])
    expect(box().get('li strong').text()).toBe('glue')
    expect(box().get('li code').text()).toBe('python file.py')
    // Après le contenu de la section, avant la navigation.
    const html = wrapper.get('[data-test="course-section"]').html()
    expect(html.indexOf('key-takeaways')).toBeGreaterThan(html.indexOf('print'))

    await wrapper.get('[data-test="toc-3"]').trigger('click')
    await flushPromises()
    expect(box().findAll('li')).toHaveLength(4)
  })

  it('links to the key takeaways summary from the header and the end of the course', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper, router } = await openCourse('/courses/python-basics?section=3')

    expect(wrapper.get('[data-test="course-takeaways-link"]').attributes('href')).toBe('/courses/python-basics/takeaways')
    await wrapper.get('[data-test="review-takeaways"]').trigger('click')
    await flushPromises()
    await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('course-takeaways'))
  })

  it('shows no takeaways box nor summary link for sections without takeaways', async () => {
    loginAs()
    const course = sampleCourse()
    course.sections = course.sections.map(({ keyTakeaways, ...s }) => s)
    serveCourse(fetchMock, course)
    const { wrapper } = await openCourse()

    expect(wrapper.find('[data-test="key-takeaways"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="course-takeaways-link"]').exists()).toBe(false)
  })

  it('navigates between sections with next, previous and the table of contents', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper, router } = await openCourse()
    const title = () => wrapper.get('[data-test="section-title"]').text()

    expect(wrapper.get('[data-test="previous-section"]').attributes('disabled')).toBeDefined()
    await wrapper.get('[data-test="next-section"]').trigger('click')
    await flushPromises()
    expect(title()).toBe('Variables')
    expect(router.currentRoute.value.query.section).toBe('2')
    // Formule KaTeX (chargé à la demande) et image de la section 2.
    await vi.waitFor(() => expect(wrapper.find('[data-test="markdown"] .katex').exists()).toBe(true))
    expect(wrapper.get('[data-test="markdown"] img').attributes('src')).toBe('/api/courses/assets/vars.svg')

    await wrapper.get('[data-test="toc-3"]').trigger('click')
    await flushPromises()
    expect(title()).toBe('Functions')
    expect(wrapper.get('[data-test="toc-3"]').attributes('aria-current')).toBe('step')
    expect(wrapper.get('[data-test="next-section"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('[data-test="course-end"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="take-exam"]').text()).toContain('Take the exam')
    expect(wrapper.get('[data-test="take-exam"]').attributes('href')).toBe('/courses/python-basics/exam')
    // Story #41 : résumé de la leçon à la fin du cours, AVANT le lien vers l'examen.
    const summary = wrapper.get('[data-test="course-end"] [data-test="lesson-summary"]')
    await vi.waitFor(() => expect(summary.findAll('li')).toHaveLength(3))
    expect(summary.get('h3').text()).toBe('Lesson summary')
    expect(summary.get('li strong').text()).toBe('glue')
    expect(summary.get('[data-test="lesson-summary-intro"]').exists()).toBe(true)
    const end = wrapper.get('[data-test="course-end"]').element
    expect(end.querySelector('[data-test="lesson-summary"]')
      .compareDocumentPosition(end.querySelector('[data-test="take-exam"]')) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()

    await wrapper.get('[data-test="previous-section"]').trigger('click')
    await flushPromises()
    expect(title()).toBe('Variables')
    expect(wrapper.find('[data-test="course-end"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="lesson-summary"]').exists()).toBe(false)
  })

  it('records every section change as the last opened section and marks it read', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ readSections: [], status: 'IN_PROGRESS' }))
    const { wrapper } = await openCourse()

    expect(progressCalls(fetchMock)).toEqual([['/api/progress/python-basics', 'PUT', 1]])
    expect(wrapper.find('[data-test="toc-read-1"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="toc-read-2"]').exists()).toBe(false)

    await wrapper.get('[data-test="next-section"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="previous-section"]').trigger('click')
    await flushPromises()
    // Revenir à une section déjà lue l'enregistre aussi comme dernière section ouverte.
    expect(progressCalls(fetchMock).map((c) => c[2])).toEqual([1, 2, 1])
    expect(wrapper.find('[data-test="toc-read-2"]').exists()).toBe(true)
  })

  it('opens the section given in the URL (Continue button of the roadmap) and records it', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS' }))
    const { wrapper } = await openCourse('/courses/python-basics?section=2')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Variables')
    expect(progressCalls(fetchMock)).toEqual([['/api/progress/python-basics', 'PUT', 2]])
  })

  it('restores the saved reading position when the course is reopened without a section (story #55)', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1, 2, 3], lastSection: 3 }))
    const { wrapper, router } = await openCourse()
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Functions')
    expect(wrapper.get('[data-test="toc-3"]').attributes('aria-current')).toBe('step')
    expect(wrapper.get('[data-test="course-resumed"]').text()).toContain('section 3 of 3')
    // La position enregistrée n'est pas écrasée par la première section.
    expect(progressCalls(fetchMock)).toEqual([['/api/progress/python-basics', 'PUT', 3]])

    await wrapper.get('[data-test="restart-course"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.section).toBe('1')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Why Python')
    expect(wrapper.find('[data-test="course-resumed"]').exists()).toBe(false)
    expect(progressCalls(fetchMock).map((c) => c[2])).toEqual([3, 1])
  })

  it('scrolls back inside the saved section and keeps that scroll position (story #110)', async () => {
    loginAs()
    const scrollTo = vi.fn()
    vi.stubGlobal('scrollTo', scrollTo)
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1, 2], lastSection: 2, lastSectionScroll: 50 }))
    // Section de 3000 px dont le haut est à 200 px du haut du document, fenêtre de 1000 px (jsdom : 768 par défaut).
    const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(1000)
    const rect = vi.spyOn(Element.prototype, 'getBoundingClientRect').mockReturnValue({ top: 200, height: 3000 })
    const { wrapper } = await openCourse()
    await vi.waitFor(() => expect(scrollTo).toHaveBeenCalledWith({ top: 200 + 1000, behavior: 'auto' }))
    expect(wrapper.get('[data-test="course-scroll-restored"]').text()).toContain('stopped reading')
    // La réouverture conserve le défilement enregistré (pas de retour en haut côté serveur).
    const bodies = fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time')).map(([, o]) => JSON.parse(o.body))
    expect(bodies).toEqual([{ section: 2, scroll: 50 }])
    wrapper.unmount()
    rect.mockRestore()
    innerHeight.mockRestore()
  })

  it('records the scroll position inside the section after a pause in scrolling (story #110)', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1] }))
    const { wrapper } = await openCourse('/courses/python-basics?section=1')
    vi.useFakeTimers()
    const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(1000)
    try {
      const section = wrapper.get('[data-test="course-section"]').element
      section.getBoundingClientRect = () => ({ top: -750, height: 2500 })
      window.dispatchEvent(new Event('scroll'))
      window.dispatchEvent(new Event('scroll'))
      await vi.advanceTimersByTimeAsync(1000)
      // Une seule requête par pause de lecture, avec le défilement dans la section (750 / (2500 - 1000) = 50 %).
      const bodies = () => fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time')).map(([, o]) => JSON.parse(o.body))
      expect(bodies()).toEqual([{ section: 1 }, { section: 1, scroll: 50 }])
      // Même position : rien de plus ; quitter la page enregistre la dernière position.
      window.dispatchEvent(new Event('scroll'))
      await vi.advanceTimersByTimeAsync(1000)
      expect(bodies()).toHaveLength(2)
      section.getBoundingClientRect = () => ({ top: -1500, height: 2500 })
      window.dispatchEvent(new Event('scroll'))
      wrapper.unmount()
      expect(bodies()).toEqual([{ section: 1 }, { section: 1, scroll: 50 }, { section: 1, scroll: 100 }])
    } finally {
      vi.useRealTimers()
      innerHeight.mockRestore()
    }
  })

  // Story #156 : la section n'est TERMINÉE (série) que lorsque la fin de son contenu a été vue, une seule fois.
  it('reports the end of the section once, when the last key takeaway becomes visible (story #156)', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1] }))
    const { wrapper } = await openCourse('/courses/python-basics?section=1')
    const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(1000)
    try {
      const bodies = () => fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time')).map(([, o]) => JSON.parse(o.body))
      const section = wrapper.get('[data-test="course-section"]').element
      const content = wrapper.get('[data-test="course-glossary-scope"]').element
      section.getBoundingClientRect = () => ({ top: -750, height: 2500 })
      // Fin du contenu encore sous la fenêtre : rien.
      content.getBoundingClientRect = () => ({ top: -700, height: 2300, bottom: 1600 })
      window.dispatchEvent(new Event('scroll'))
      expect(bodies().some((b) => b.reachedEnd)).toBe(false)
      // Fin visible : envoyée une fois, avec la position.
      content.getBoundingClientRect = () => ({ top: -1400, height: 2300, bottom: 900 })
      window.dispatchEvent(new Event('scroll'))
      window.dispatchEvent(new Event('scroll'))
      await flushPromises()
      const ends = bodies().filter((b) => b.reachedEnd)
      expect(ends).toHaveLength(1)
      expect(ends[0]).toMatchObject({ section: 1, reachedEnd: true, scroll: 50 })
    } finally {
      innerHeight.mockRestore()
      wrapper.unmount()
    }
  })

  // Story #161 : fin vue trop tôt (défilement rapide) => pas terminée ; le temps de lecture est déclaré AVANT la fin
  // vue, puis la fin est renvoyée après le temps manquant, seulement s'il y a eu de la lecture active entre-temps.
  it('sends the reading time before the end of the section and resends the end after the missing reading time (story #161)', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1] }))
    const serve = fetchMock.getMockImplementation()
    let ends = 0
    fetchMock.mockImplementation((url, options = {}) => {
      const body = options.body ? JSON.parse(options.body) : {}
      if (/\/api\/progress\/[^/]+$/.test(url) && body.reachedEnd) {
        ends += 1
        return jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: false, lastSection: 1,
          readSections: [1], totalSections: 2, allSectionsRead: false,
          sectionCompleted: ends > 1, completionAvailableInSeconds: ends > 1 ? null : 30 })
      }
      return serve(url, options)
    })
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    const { wrapper } = await openCourse('/courses/python-basics?section=1')
    const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(1000)
    try {
      const calls = () => fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/progress/'))
        .map(([url, o]) => (url.endsWith('/time') ? 'time' : JSON.parse(o.body).reachedEnd ? 'end' : 'visit'))
      const section = wrapper.get('[data-test="course-section"]').element
      const content = wrapper.get('[data-test="course-glossary-scope"]').element
      section.getBoundingClientRect = () => ({ top: -750, height: 2500 })
      content.getBoundingClientRect = () => ({ top: -1400, height: 2300, bottom: 900 })
      await vi.advanceTimersByTimeAsync(5000) // 5 s de lecture active
      window.dispatchEvent(new Event('scroll'))
      await vi.advanceTimersByTimeAsync(0)
      await flushPromises()
      // temps de lecture déclaré PUIS fin vue
      expect(calls().filter((c) => c !== 'visit')).toEqual(['time', 'end'])
      // lecture active (interaction il y a moins de 2 min) : la fin est renvoyée au bout du temps manquant, avec le
      // temps lu avant elle
      await vi.advanceTimersByTimeAsync(30_000)
      await flushPromises()
      expect(calls().filter((c) => c !== 'visit').slice(-2)).toEqual(['time', 'end'])
      expect(ends).toBe(2)
      // terminée : plus rien
      await vi.advanceTimersByTimeAsync(120_000)
      expect(ends).toBe(2)
    } finally {
      innerHeight.mockRestore()
      wrapper.unmount()
      vi.useRealTimers()
    }
  })

  it('stops resending the end of the section while the page is left open without reading (story #161)', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1] }))
    const serve = fetchMock.getMockImplementation()
    let ends = 0
    fetchMock.mockImplementation((url, options = {}) => {
      const body = options.body ? JSON.parse(options.body) : {}
      if (/\/api\/progress\/[^/]+$/.test(url) && body.reachedEnd) {
        ends += 1
        return jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: false, lastSection: 1,
          readSections: [1], totalSections: 2, allSectionsRead: false, sectionCompleted: false,
          completionAvailableInSeconds: 30 })
      }
      return serve(url, options)
    })
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'Date'] })
    const { wrapper } = await openCourse('/courses/python-basics?section=1')
    const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(1000)
    try {
      wrapper.get('[data-test="course-section"]').element.getBoundingClientRect = () => ({ top: -750, height: 2500 })
      wrapper.get('[data-test="course-glossary-scope"]').element.getBoundingClientRect = () => ({ top: -1400, height: 2300, bottom: 900 })
      window.dispatchEvent(new Event('scroll'))
      // l'apprenant reste actif 2 min après sa dernière interaction (STUDY_IDLE_MS), puis plus rien n'est lu
      await vi.advanceTimersByTimeAsync(10 * 60_000)
      await flushPromises()
      const afterIdle = ends
      expect(afterIdle).toBeGreaterThan(1)
      expect(afterIdle).toBeLessThanOrEqual(6)
      await vi.advanceTimersByTimeAsync(10 * 60_000)
      expect(ends).toBe(afterIdle)
      // il reprend sa lecture : la fin est de nouveau renvoyée
      window.dispatchEvent(new Event('keydown'))
      await vi.advanceTimersByTimeAsync(60_000)
      await flushPromises()
      expect(ends).toBeGreaterThan(afterIdle)
    } finally {
      innerHeight.mockRestore()
      wrapper.unmount()
      vi.useRealTimers()
    }
  })

  it('restores the reading anchor (same block, same part of it) before the section percentage (story #112)', async () => {
    loginAs()
    const scrollTo = vi.fn()
    vi.stubGlobal('scrollTo', scrollTo)
    const { blockKey } = await import('../src/components/statuses')
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1, 2], lastSection: 2, lastSectionScroll: 50,
      lastSectionAnchor: { block: 0, key: null, offset: 40 } }))
    const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(1000)
    // Tout élément : haut à 200 px, 3000 px de haut ; le 1er bloc du contenu est donc à 200 px.
    const rect = vi.spyOn(Element.prototype, 'getBoundingClientRect').mockReturnValue({ top: 200, height: 3000 })
    const { wrapper } = await openCourse()
    // Ancre : 1er bloc lu à 40 % => 200 + 1200 (et non 200 + 1000 du pourcentage de la section).
    await vi.waitFor(() => expect(scrollTo).toHaveBeenCalledWith({ top: 200 + 1200, behavior: 'auto' }))
    const bodies = () => fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time')).map(([, o]) => JSON.parse(o.body))
    // La réouverture conserve la position enregistrée, ancre comprise.
    expect(bodies()).toEqual([{ section: 2, scroll: 50, block: 0, blockOffset: 40 }])
    // Défilement : l'ancre envoyée nomme le bloc en haut de la fenêtre et son empreinte.
    rect.mockReturnValue({ top: -300, height: 1000 })
    vi.useFakeTimers()
    try {
      window.dispatchEvent(new Event('scroll'))
      await vi.advanceTimersByTimeAsync(1000)
    } finally {
      vi.useRealTimers()
    }
    const firstBlock = wrapper.get('[data-test="markdown"]').element.children[0]
    // (Filtré sur la section 2 : un composant d'un test précédent encore monté écoute aussi le défilement.)
    expect(bodies().filter((b) => b.section === 2)[1]).toEqual({ section: 2, scroll: 0, block: 0, blockKey: blockKey(firstBlock.textContent), blockOffset: 30 })
    wrapper.unmount()
    rect.mockRestore()
    innerHeight.mockRestore()
  })

  it('opens another section at its top, without restoring the scroll of the saved one (story #110)', async () => {
    loginAs()
    const scrollTo = vi.fn()
    vi.stubGlobal('scrollTo', scrollTo)
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', lastSection: 3, lastSectionScroll: 40 }))
    const { wrapper } = await openCourse('/courses/python-basics?section=2')
    await flushPromises()
    expect(scrollTo).not.toHaveBeenCalled()
    wrapper.unmount()
    expect(wrapper.find('[data-test="course-scroll-restored"]').exists()).toBe(false)
    const bodies = fetchMock.mock.calls.filter(([url]) => url.startsWith('/api/progress/') && !url.endsWith('/time')).map(([, o]) => JSON.parse(o.body))
    expect(bodies).toEqual([{ section: 2 }])
  })

  it('prefers the section of the URL to the saved reading position', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', lastSection: 3 }))
    const { wrapper } = await openCourse('/courses/python-basics?section=2')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Variables')
    expect(wrapper.find('[data-test="course-resumed"]').exists()).toBe(false)
  })

  it('starts at the first section without notice when nothing was saved or the section is gone', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', lastSection: 9 }))
    const { wrapper } = await openCourse()
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Why Python')
    expect(wrapper.find('[data-test="course-resumed"]').exists()).toBe(false)
  })

  it('moving on from the restored section records the new position', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS', readSections: [1, 2], lastSection: 2 }))
    const { wrapper } = await openCourse()
    await wrapper.get('[data-test="next-section"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Functions')
    expect(wrapper.find('[data-test="course-resumed"]').exists()).toBe(false)
    expect(progressCalls(fetchMock).map((c) => c[2])).toEqual([2, 3])
  })

  it('keeps showing the section when recording it fails', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleCourse({ status: 'IN_PROGRESS', readSections: [] })))
      .mockReturnValueOnce(jsonResponse(500, { message: 'Boom' }))
    const { wrapper } = await openCourse()
    expect(fetchMock).toHaveBeenCalledTimes(3) // cours, section enregistrée, question de rappel (sans réponse)
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Why Python')
    expect(wrapper.find('[data-test="toc-read-1"]').exists()).toBe(false)
  })

  it('unlocks the exam link only once every section has been read', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ readSections: [3] }))
    const { wrapper } = await openCourse('/courses/python-basics?section=3')

    // Section 1 et 2 jamais affichées : l'examen reste fermé.
    expect(wrapper.find('[data-test="take-exam"]').exists()).toBe(false)
    expect(wrapper.get('[data-test="exam-locked"]').text()).toBe('The exam unlocks once every section has been read (1/3 read so far).')

    await wrapper.get('[data-test="toc-1"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="toc-2"]').trigger('click')
    await flushPromises()
    await wrapper.get('[data-test="toc-3"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-test="take-exam"]').text()).toContain('Take the exam')
  })

  it('keeps the exam open for a validated course (spaced reviews)', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'VALIDATED', readSections: [] }))
    const { wrapper } = await openCourse('/courses/python-basics?section=3')
    expect(wrapper.get('[data-test="take-exam"]').text()).toContain('Retake the exam')
  })

  it('opens the section given in the URL and falls back to the first one when invalid', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse()))
    let { wrapper } = await openCourse('/courses/python-basics?section=3')
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Functions')
    wrapper.unmount()

    ;({ wrapper } = await openCourse('/courses/python-basics?section=99'))
    expect(wrapper.get('[data-test="section-title"]').text()).toBe('Why Python')
  })

  it('tells the learner when the course content is not written yet', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(200, sampleCourse({ sections: [], durationMinutes: 0, duration: null })))
    const { wrapper } = await openCourse()

    expect(wrapper.find('[data-test="course-empty"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="course-reading"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="course-duration"]').exists()).toBe(false) // durée = contenu : aucune
  })

  it('lists the missing prerequisites of a locked course', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(403, {
      message: 'This course is locked. Validate its prerequisite modules first.',
      errors: {},
      missingPrerequisites: [
        { stepId: 'python', stepTitle: 'Python', courseId: 'python-oop-and-modules', courseTitle: 'Modules, Packages and OOP' },
        { stepId: 'python', stepTitle: 'Python', courseId: 'python-numpy-pandas', courseTitle: 'NumPy and pandas' }
      ]
    }))
    const { wrapper } = await openCourse('/courses/math-linear-algebra')

    const error = wrapper.get('[data-test="course-error"]')
    expect(error.text()).toContain('This course is locked.')
    const items = error.findAll('[data-test="course-prerequisites"] li').map((li) => li.text())
    expect(items).toEqual(['Modules, Packages and OOP (Python)', 'NumPy and pandas (Python)'])
    expect(wrapper.find('[data-test="course-section"]').exists()).toBe(false)
  })

  it('names a required step that has no course yet', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(403, {
      message: 'This course is locked. Validate its prerequisite modules first.',
      errors: {},
      missingPrerequisites: [{ stepId: 'math', stepTitle: 'Mathematics', courseId: null, courseTitle: null, emptyStep: true }]
    }))
    const { wrapper } = await openCourse('/courses/ml-fundamentals')

    const item = wrapper.get('[data-test="missing-step:math"]')
    expect(item.text()).toBe('Mathematics has no course yet')
  })

  it('shows a not found message for an unknown course', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(404, { message: 'Course not found.', errors: {} }))
    const { wrapper } = await openCourse('/courses/nope')
    expect(wrapper.get('[data-test="course-error"]').text()).toContain('Course not found.')
    expect(wrapper.find('[data-test="retry"]').exists()).toBe(false)
  })

  it('returns to the login page, keeping the course as redirect, when the session is rejected', async () => {
    loginAs()
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.', errors: {} }))
    const { router, auth } = await openCourse('/courses/python-basics?section=2')
    await settle() // page de connexion chargée à la demande (story #120)
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/python-basics?section=2')
    expect(auth.user).toBeNull()
  })

  it('requires authentication', async () => {
    const { router } = await openCourse()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/python-basics')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('is reachable from the roadmap for unlocked courses only', async () => {
    loginAs()
    fetchMock.mockReturnValueOnce(jsonResponse(200, sampleRoadmap())).mockReturnValueOnce(jsonResponse(200, sampleRoadmaps()))
      .mockReturnValueOnce(jsonResponse(200, sampleCourse({ id: 'math-calculus' })))
    const { wrapper, router } = await openCourse('/roadmap')

    expect(wrapper.find('[data-test="course-ml-fundamentals"] a').exists()).toBe(false)
    await wrapper.get('[data-test="course-math-calculus"] a[data-test="course-title"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/courses/math-calculus')
    expect(fetchMock.mock.calls[2][0]).toBe('/api/courses/math-calculus')
    expect(wrapper.find('[data-test="course-heading"]').exists()).toBe(true)

    await wrapper.get('[data-test="back-to-roadmap"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('roadmap')
  })

  it('starts an available course by recording its first section, then reloads the roadmap', async () => {
    loginAs()
    serveCourse(fetchMock)
    const { wrapper } = await openCourse()

    expect(fetchMock.mock.calls.map((c) => [c[0], c[1].method ?? 'GET'])).toEqual([
      ['/api/courses/python-basics', 'GET'],
      ['/api/progress/python-basics', 'PUT'],
      ['/api/courses/python-basics/sections/1/recall', 'GET'],
      ['/api/roadmap', 'GET']
    ])
    expect(wrapper.find('[data-test="course-heading"]').exists()).toBe(true)
  })

  it('records an available course without sections as started and reloads the roadmap', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleCourse({ sections: [], readSections: [] })))
      .mockReturnValueOnce(jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: true }))
      .mockReturnValueOnce(jsonResponse(200, sampleRoadmap()))
    await openCourse()

    expect(fetchMock.mock.calls.map((c) => [c[0], c[1].method])).toEqual([
      ['/api/courses/python-basics', 'GET'],
      ['/api/courses/python-basics/start', 'POST'],
      ['/api/roadmap', 'GET']
    ])
  })

  it('does not start again a course already in progress or validated', async () => {
    loginAs()
    serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS' }))
    await openCourse()
    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual(['/api/courses/python-basics', '/api/progress/python-basics',
      '/api/courses/python-basics/sections/1/recall'])
  })

  it('keeps showing the course when recording the start fails', async () => {
    loginAs()
    fetchMock
      .mockReturnValueOnce(jsonResponse(200, sampleCourse({ sections: [], readSections: [] })))
      .mockReturnValueOnce(jsonResponse(500, { message: 'Boom' }))
    const { wrapper, auth } = await openCourse()

    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(wrapper.find('[data-test="course-heading"]').exists()).toBe(true)
    expect(auth.user).not.toBeNull()
  })

  describe('quick recall quiz (story #56/#28)', () => {
    const recallServer = (overrides = {}) => (url, options) => {
      const section = Number(url.match(/sections\/(\d+)\/recall/)[1])
      if (/\/skip$/.test(url)) return jsonResponse(200, { courseId: 'python-basics', section, skippedQuestionIds: JSON.parse(options.body).questionIds, skippedAt: '2026-12-06T10:00:00Z' })
      if (options.method === 'POST') {
        const { questionId } = JSON.parse(options.body)
        return jsonResponse(200, sampleRecallResult(false, { section, questionId }))
      }
      return jsonResponse(200, sampleRecall({ section, ...overrides }))
    }

    it('asks it after the key takeaways and before moving on to the next section', async () => {
      loginAs()
      serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS' }), recallServer())
      const { wrapper, router } = await openCourse()
      await flushPromises()

      const html = wrapper.get('[data-test="course-section"]').html()
      expect(html.indexOf('section-recall')).toBeGreaterThan(html.indexOf('key-takeaways'))
      expect(html.indexOf('section-recall')).toBeLessThan(html.indexOf('next-section'))

      // « Next » montre le quiz tant qu'il n'est ni terminé ni passé.
      await wrapper.get('[data-test="next-section"]').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query.section).toBeUndefined()
      expect(wrapper.get('[data-test="recall-required"]').text()).toBe('Answer or skip the quick quiz before moving on to the next section.')

      // Story #43 : réponse de mémoire : le quiz commencé masque la section et bloque la navigation.
      expect(wrapper.find('[data-test="markdown"]').exists()).toBe(true)
      await wrapper.get('[data-test="recall-start"]').trigger('click')
      await flushPromises()
      expect(wrapper.find('[data-test="markdown"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="key-takeaways"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="course-takeaways-link"]').exists()).toBe(false)
      expect(wrapper.get('[data-test="section-hidden"]').text()).toContain('Section hidden')
      expect(wrapper.get('[data-test="navigation-locked"]').text()).toBe('Finish or skip the quick quiz to move to another section.')
      expect(wrapper.get('[data-test="next-section"]').attributes('disabled')).toBeDefined()
      expect(wrapper.get('[data-test="toc-2"]').attributes('disabled')).toBeDefined()
      await wrapper.get('[data-test="toc-2"]').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query.section).toBeUndefined()

      await wrapper.get('[data-test="recall-option-why-a"]').setValue(true)
      await wrapper.get('[data-test="recall-form-why"]').trigger('submit')
      await flushPromises()
      expect(wrapper.get('[data-test="recall-expected-why"]').text()).toContain('Its libraries')
      expect(wrapper.find('[data-test="markdown"]').exists()).toBe(false) // une question reste

      await wrapper.get('[data-test="recall-option-braces-true"]').setValue(true)
      await wrapper.get('[data-test="recall-form-braces"]').trigger('submit')
      await flushPromises()
      expect(wrapper.find('[data-test="recall-required"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="navigation-locked"]').exists()).toBe(false)
      expect(wrapper.find('[data-test="section-hidden"]').exists()).toBe(false)
      await vi.waitFor(() => expect(wrapper.find('[data-test="markdown"]').exists()).toBe(true))

      await wrapper.get('[data-test="next-section"]').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query.section).toBe('2')
      expect(fetchMock.mock.calls.map((c) => c[0])).toContain('/api/courses/python-basics/sections/2/recall')
      expect(wrapper.find('[data-test="recall-summary"]').exists()).toBe(false)
    })

    it('starts the closed-book quiz on the server and saves no scroll position while the section is hidden (story #125)', async () => {
      loginAs()
      serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS' }), recallServer())
      const { wrapper } = await openCourse()
      await flushPromises()
      await wrapper.get('[data-test="recall-start"]').trigger('click')
      await flushPromises()
      const start = fetchMock.mock.calls.find(([url]) => url === '/api/courses/python-basics/sections/1/recall/start')
      expect(start?.[1].method).toBe('POST')
      // Défilement de CETTE page (50 % de la section) ; d'autres pages montées par les tests précédents envoient 0.
      const scrolled = () => fetchMock.mock.calls
        .filter(([url, o]) => url.startsWith('/api/progress/') && JSON.parse(o.body).scroll === 50)
      vi.useFakeTimers()
      const innerHeight = vi.spyOn(window, 'innerHeight', 'get').mockReturnValue(1000)
      try {
        wrapper.get('[data-test="course-section"]').element.getBoundingClientRect = () => ({ top: -750, height: 2500 })
        window.dispatchEvent(new Event('scroll'))
        await vi.advanceTimersByTimeAsync(1000)
        wrapper.unmount()
        // Le serveur verrait sinon la section « réaffichée » et compterait les réponses « livre ouvert ».
        expect(scrolled()).toHaveLength(0)
      } finally {
        vi.useRealTimers()
        innerHeight.mockRestore()
      }
    })

    it('lets the learner skip the quiz, records it, then move on', async () => {
      loginAs()
      serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS' }), recallServer())
      const { wrapper, router } = await openCourse()
      await flushPromises()
      await wrapper.get('[data-test="recall-skip"]').trigger('click')
      await flushPromises()
      const skip = fetchMock.mock.calls.find((c) => c[0].endsWith('/recall/skip'))
      expect(skip[0]).toBe('/api/courses/python-basics/sections/1/recall/skip')
      expect(JSON.parse(skip[1].body)).toEqual({ questionIds: ['why', 'braces'] })
      await wrapper.get('[data-test="next-section"]').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query.section).toBe('2')
    })

    it('lets the learner move on when the section quiz was answered on a previous visit', async () => {
      loginAs()
      serveCourse(fetchMock, sampleCourse({ status: 'IN_PROGRESS' }), recallServer({ answeredBefore: true }))
      const { wrapper, router } = await openCourse()
      await flushPromises()
      expect(wrapper.find('[data-test="section-recall"]').exists()).toBe(true)
      await wrapper.get('[data-test="next-section"]').trigger('click')
      await flushPromises()
      expect(router.currentRoute.value.query.section).toBe('2')
    })
  })
})
