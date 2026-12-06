import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { expiresIn, jsonResponse, loginAs, mountAt, sampleExam, sampleRoadmap } from './helpers'
import { useRoadmapStore } from '../src/stores/roadmap'

const KEY = 'learnai.session'
const ada = { id: 'u1', email: 'ada@example.com' }

/** Ce que voit cet onglet quand un AUTRE onglet modifie le localStorage partagé. */
function otherTabWrites(value) {
  const oldValue = localStorage.getItem(KEY)
  if (value === null) localStorage.removeItem(KEY)
  else localStorage.setItem(KEY, JSON.stringify(value))
  window.dispatchEvent(new StorageEvent('storage', { key: KEY, oldValue, newValue: localStorage.getItem(KEY) }))
}

describe('session synchronised across browser tabs', () => {
  let fetchMock

  beforeEach(() => {
    localStorage.clear()
    fetchMock = vi.fn((url) => {
      if (url.includes('/api/exams/')) return jsonResponse(200, sampleExam())
      if (url.includes('placement')) return jsonResponse(404, { message: 'No placement result yet.', errors: {} })
      return jsonResponse(200, sampleRoadmap())
    })
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => vi.unstubAllGlobals())

  it('leaves a protected page as soon as another tab logs out, without any request', async () => {
    loginAs(ada)
    const { router, auth, wrapper } = await mountAt('/courses/python-basics/exam')
    await flushPromises()
    const calls = fetchMock.mock.calls.length

    otherTabWrites(null)
    await flushPromises()

    expect(auth.user).toBeNull()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/python-basics/exam')
    expect(wrapper.find('[data-test="current-user"]').exists()).toBe(false)
    expect(fetchMock.mock.calls.length).toBe(calls)
  })

  it('clears the learner data when another tab logs out (also after "log out everywhere")', async () => {
    loginAs(ada)
    const { router } = await mountAt('/roadmap')
    await flushPromises()
    const roadmap = useRoadmapStore()
    expect(roadmap.roadmap).not.toBeNull()

    otherTabWrites(null)
    await flushPromises()

    expect(roadmap.roadmap).toBeNull()
    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBeUndefined()
  })

  it('follows a login made in another tab', async () => {
    const { router, auth } = await mountAt('/login?redirect=/profile')
    expect(router.currentRoute.value.name).toBe('login')

    otherTabWrites({ user: ada, expiresAt: expiresIn(3600) })
    await flushPromises()

    expect(auth.user).toEqual(ada)
    expect(router.currentRoute.value.fullPath).toBe('/profile')
  })

  it('goes back to the dashboard when another tab logs in as someone else', async () => {
    loginAs(ada)
    const { router, auth } = await mountAt('/profile')
    await flushPromises()

    otherTabWrites({ user: { id: 'u2', email: 'bob@example.com' }, expiresAt: expiresIn(3600) })
    await flushPromises()

    expect(auth.user.email).toBe('bob@example.com')
    expect(router.currentRoute.value.name).toBe('dashboard')
  })

  it('takes a renewed expiry from another tab and ignores unrelated keys', async () => {
    loginAs(ada, 60)
    const { router, auth } = await mountAt('/roadmap')
    await flushPromises()
    const renewed = expiresIn(7 * 24 * 3600)

    otherTabWrites({ user: ada, expiresAt: renewed })
    window.dispatchEvent(new StorageEvent('storage', { key: 'other', newValue: 'x' }))
    await flushPromises()

    expect(auth.expiresAt).toBe(renewed)
    expect(router.currentRoute.value.name).toBe('roadmap')
  })
})
