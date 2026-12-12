import { describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { mount } from '@vue/test-utils'
import {
  MAX_PENDING_AGE_MS, PENDING_STORAGE_KEY, createStudyTimeOutbox, isRetriable, slicesToResend
} from '../src/studyTimeOutbox'
import { ACTIVITY_FLUSH_MS, useActivityStudyTime } from '../src/composables/useActivityStudyTime'

function memoryStorage() {
  const data = new Map()
  return {
    getItem: (k) => (data.has(k) ? data.get(k) : null),
    setItem: (k, v) => data.set(k, String(v)),
    removeItem: (k) => data.delete(k)
  }
}

describe('study time outbox (story #157)', () => {
  it('keeps a slice whose sending failed and resends it before the next one', async () => {
    let now = 1_000_000
    const storage = memoryStorage()
    const send = vi.fn()
      .mockRejectedValueOnce(Object.assign(new Error('offline'), { status: 0 }))
      .mockResolvedValue({})
    const outbox = createStudyTimeOutbox({ send, storage, now: () => now, userId: () => 'u1' })

    expect(await outbox.report({ kind: 'reading', courseId: 'c', section: 1, seconds: 60 })).toBe(false)
    expect(outbox.pending()).toHaveLength(1)
    expect(storage.getItem(PENDING_STORAGE_KEY)).toContain('"seconds":60')

    now += 60_000
    expect(await outbox.report({ kind: 'reading', courseId: 'c', section: 2, seconds: 60 })).toBe(true)
    expect(send).toHaveBeenCalledTimes(3)
    expect(send.mock.calls[1][0]).toMatchObject({ courseId: 'c', section: 1, seconds: 60 }) // renvoyée d'abord
    expect(send.mock.calls[2][0]).toMatchObject({ courseId: 'c', section: 2, seconds: 60 })
    expect(outbox.pending()).toEqual([])
  })

  it('forgets slices refused for good, of another account or too old', async () => {
    let now = 5_000_000
    const storage = memoryStorage()
    const send = vi.fn().mockRejectedValueOnce(Object.assign(new Error('bad'), { status: 400 }))
    const outbox = createStudyTimeOutbox({ send, storage, now: () => now, userId: () => 'u1' })
    await outbox.report({ kind: 'activity', activity: 'GLOSSARY', seconds: 30 })
    expect(outbox.pending()).toEqual([]) // 400 : jamais renvoyée

    const kept = [
      { kind: 'activity', activity: 'GLOSSARY', seconds: 30, userId: 'u2', at: now }, // autre compte
      { kind: 'activity', activity: 'GLOSSARY', seconds: 30, userId: 'u1', at: now - MAX_PENDING_AGE_MS - 1 }
    ]
    expect(slicesToResend(kept, 'u1', now)).toEqual([])
    expect(isRetriable({ status: 503 })).toBe(true)
    expect(isRetriable({ status: 429 })).toBe(true)
    expect(isRetriable({ status: 404 })).toBe(false)
    expect(isRetriable(new TypeError('failed to fetch'))).toBe(true)
  })

  it('merges resent slices of the same target and splits them in slices of at most 300 s', () => {
    const now = 10_000_000
    const slice = (seconds, at) => ({ kind: 'reading', courseId: 'c', section: 1, seconds, userId: 'u', at })
    const out = slicesToResend([slice(200, now - 2000), slice(250, now - 1000),
      { kind: 'activity', activity: 'WEEKLY_QUIZ', seconds: 20, userId: 'u', at: now }], 'u', now)
    expect(out.map((s) => s.seconds)).toEqual([300, 150, 20])
    expect(out[0].at).toBe(now - 2000)
  })

  it('an activity screen declares its active time every minute and when it is left', async () => {
    vi.useFakeTimers()
    try {
      const report = vi.fn()
      const Screen = defineComponent({
        setup() {
          useActivityStudyTime('WEEKLY_QUIZ', { report })
          return () => h('p', 'quiz')
        }
      })
      const wrapper = mount(Screen)
      window.dispatchEvent(new Event('keydown'))
      vi.advanceTimersByTime(ACTIVITY_FLUSH_MS)
      expect(report).toHaveBeenCalledWith('WEEKLY_QUIZ', 60, undefined)
      window.dispatchEvent(new Event('pointerdown'))
      vi.advanceTimersByTime(10_000)
      wrapper.unmount()
      expect(report).toHaveBeenLastCalledWith('WEEKLY_QUIZ', 10, { keepalive: true })
      vi.advanceTimersByTime(ACTIVITY_FLUSH_MS)
      expect(report).toHaveBeenCalledTimes(2) // plus rien après le départ
    } finally {
      vi.useRealTimers()
    }
  })
})
