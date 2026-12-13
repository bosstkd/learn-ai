import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../src/services/api'
import { jsonResponse } from './helpers'

describe('api client', () => {
  let fetchMock
  let unauthorized

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    unauthorized = vi.fn()
    api.onUnauthorized(unauthorized)
  })

  afterEach(() => {
    api.onUnauthorized(null)
    vi.unstubAllGlobals()
  })

  it('serves the default roadmap without parameter and another one with roadmapId', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, {}))
    await api.getRoadmap()
    await api.getRoadmap('data engineer')
    await api.getRoadmaps()
    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual([
      '/api/roadmap',
      '/api/roadmap?roadmapId=data%20engineer',
      '/api/roadmaps'
    ])
  })

  it('reads the exam history of a course', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, { attempts: 2 }))
    const history = await api.getExamHistory('python-basics')
    expect(fetchMock.mock.calls[0][0]).toBe('/api/exams/python-basics/attempts')
    expect(fetchMock.mock.calls[0][1].method).toBe('GET')
    expect(history.attempts).toBe(2)
  })

  it('reads the flashcards due today and sends a self-rating', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, { dueCount: 0, cards: [] }))
    await api.getDueFlashcards()
    await api.getDueFlashcards('data-roadmap')
    await api.reviewFlashcard('python-basics:types', 'HARD')
    expect(fetchMock.mock.calls.map(([u]) => u)).toEqual([
      '/api/reviews/due', '/api/reviews/due?roadmapId=data-roadmap', '/api/reviews/python-basics%3Atypes'
    ])
    expect(fetchMock.mock.calls[2][1].method).toBe('POST')
    expect(JSON.parse(fetchMock.mock.calls[2][1].body)).toEqual({ rating: 'HARD' })
  })

  // Story #94 : le « jour » des révisions suit le fuseau du navigateur, envoyé avec chaque requête de révision.
  it('sends the time zone of the browser with the flashcard requests', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, { dueCount: 0, cards: [] }))
    const spy = vi.spyOn(Intl.DateTimeFormat.prototype, 'resolvedOptions').mockReturnValue({ timeZone: 'Europe/Paris' })
    try {
      expect(api.browserTimeZone()).toBe('Europe/Paris')
      await api.getDueFlashcards()
      await api.reviewFlashcard('python-basics:types', 'GOOD')
      for (const [, options] of fetchMock.mock.calls) {
        expect(options.headers[api.TIME_ZONE_HEADER]).toBe('Europe/Paris')
      }
      spy.mockReturnValue({})
      await api.getDueFlashcards()
      expect(fetchMock.mock.calls[2][1].headers[api.TIME_ZONE_HEADER]).toBeUndefined()
    } finally {
      spy.mockRestore()
    }
  })

  it('reads the key takeaways of a course from their own route', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, { id: 'python-basics', sections: [] }))
    await api.getCourseTakeaways('python-basics')
    expect(fetchMock.mock.calls[0][0]).toBe('/api/courses/python-basics/takeaways')
    expect(fetchMock.mock.calls[0][1].method).toBe('GET')
  })

  it('starts a course with a POST', async () => {
    fetchMock.mockReturnValue(jsonResponse(200, { courseId: 'python-basics', status: 'IN_PROGRESS', started: true }))
    const result = await api.startCourse('python-basics')
    expect(fetchMock.mock.calls[0][0]).toBe('/api/courses/python-basics/start')
    expect(fetchMock.mock.calls[0][1].method).toBe('POST')
    expect(result.started).toBe(true)
  })

  it('notifies a 401 on an authenticated endpoint, then rejects', async () => {
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Authentication required.' }))
    await expect(api.getRoadmaps()).rejects.toMatchObject({ status: 401 })
    expect(unauthorized).toHaveBeenCalledTimes(1)
  })

  it('does not treat a 401 from the auth endpoints as a refused session', async () => {
    fetchMock.mockReturnValue(jsonResponse(401, { message: 'Invalid email or password.' }))
    await expect(api.login('ada@example.com', 'wrong-password1')).rejects.toMatchObject({ status: 401 })
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('does not notify other errors', async () => {
    fetchMock.mockReturnValue(jsonResponse(403, { message: 'Forbidden' }))
    await expect(api.startCourse('ml-fundamentals')).rejects.toMatchObject({ status: 403 })
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('exposes the missing prerequisites of a locked course separately from field errors', async () => {
    const missing = [{ stepId: 'python', stepTitle: 'Python', courseId: 'python-basics', courseTitle: 'Python Basics' }]
    fetchMock.mockReturnValueOnce(jsonResponse(403, { message: 'Locked', errors: {}, missingPrerequisites: missing }))
    await expect(api.getCourse('math-calculus')).rejects.toMatchObject({
      status: 403, fieldErrors: {}, missingPrerequisites: missing
    })
    fetchMock.mockReturnValueOnce(jsonResponse(404, { message: 'Course not found.', errors: {} }))
    await expect(api.getCourse('nope')).rejects.toMatchObject({ status: 404, missingPrerequisites: [] })
  })
})

// Story #138 : un onglet DUPLIQUÉ reçoit une copie du sessionStorage : l'identifiant mémorisé n'est repris que
// pour un rechargement, sinon l'onglet dupliqué partagerait l'identifiant de l'original.
describe('tab identifier (story #138)', () => {
  afterEach(() => {
    sessionStorage.clear()
    vi.restoreAllMocks()
  })

  it('reuses the remembered id only when the page is reloaded', () => {
    expect(api.chooseViewId('tab-one-0001', 'reload', 'fresh-0000001')).toBe('tab-one-0001')
    expect(api.chooseViewId('tab-one-0001', 'navigate', 'fresh-0000001')).toBe('fresh-0000001')
    expect(api.chooseViewId('tab-one-0001', 'back_forward', 'fresh-0000001')).toBe('fresh-0000001')
    expect(api.chooseViewId('tab-one-0001', null, 'fresh-0000001')).toBe('fresh-0000001')
    expect(api.chooseViewId('bad id!', 'reload', 'fresh-0000001')).toBe('fresh-0000001')
    expect(api.chooseViewId(null, 'reload', 'fresh-0000001')).toBe('fresh-0000001')
  })

  it('gives a duplicated tab its own id, keeps it for the whole page, and keeps it across a reload', async () => {
    sessionStorage.setItem('learnai.viewId', 'original-tab-01') // copié de l'onglet d'origine
    vi.resetModules()
    const duplicate = await import('../src/services/api')
    const id = duplicate.viewId()
    expect(id).toMatch(/^[A-Za-z0-9_-]{8,64}$/)
    expect(id).not.toBe('original-tab-01')
    expect(duplicate.viewId()).toBe(id)
    expect(sessionStorage.getItem('learnai.viewId')).toBe(id)

    vi.spyOn(performance, 'getEntriesByType').mockReturnValue([{ type: 'reload' }])
    vi.resetModules()
    const reloaded = await import('../src/services/api')
    expect(reloaded.navigationType()).toBe('reload')
    expect(reloaded.viewId()).toBe(id)
  })

  it('sends the heartbeat of the shown section with the tab id', async () => {
    const fetchMock = vi.fn().mockReturnValue(Promise.resolve(new Response(null, { status: 204 })))
    vi.stubGlobal('fetch', fetchMock)
    try {
      await api.keepCourseView('python basics', 3)
      const [url, options] = fetchMock.mock.calls[0]
      expect(url).toBe('/api/courses/python%20basics/view')
      expect(options.method).toBe('PUT')
      expect(JSON.parse(options.body)).toEqual({ section: 3 })
      expect(options.headers['X-View-Id']).toBe(api.viewId())
      expect(api.VIEW_HEARTBEAT_MS).toBe(60_000)
    } finally {
      vi.unstubAllGlobals()
    }
  })
})
