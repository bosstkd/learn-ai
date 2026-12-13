import { afterEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import { createPinia } from 'pinia'
import { createAppRouter } from '../src/router'
import { hashTarget, scrollBehavior, waitForElement } from '../src/router/scrollToHash'

// Story #156 : le lien /profile#reminders du tableau de bord défile jusqu'à la section du rappel.
describe('scroll to an anchor', () => {
  afterEach(() => {
    document.body.innerHTML = ''
    vi.useRealTimers()
  })

  it('accepts only element ids as anchors', () => {
    expect(hashTarget('#reminders')).toBe('reminders')
    expect(hashTarget('')).toBeNull()
    expect(hashTarget('#')).toBeNull()
    expect(hashTarget('#a b')).toBeNull()
    expect(hashTarget('#1x')).toBeNull()
    expect(hashTarget(undefined)).toBeNull()
  })

  it('does not scroll without an anchor', async () => {
    expect(await scrollBehavior({ hash: '' })).toBe(false)
  })

  it('scrolls to the section and moves the focus onto it', async () => {
    document.body.innerHTML = '<h2 id="reminders">Daily reminder</h2>'
    const position = await scrollBehavior({ hash: '#reminders' })
    expect(position).toEqual({ el: '#reminders', behavior: 'smooth' })
    const heading = document.getElementById('reminders')
    expect(heading.getAttribute('tabindex')).toBe('-1')
    expect(document.activeElement).toBe(heading)
  })

  it('waits for a section rendered after the page (lazy page, loaded data)', async () => {
    const pending = scrollBehavior({ hash: '#reminders' })
    setTimeout(() => {
      const h = document.createElement('h2')
      h.id = 'reminders'
      document.body.appendChild(h)
    }, 20)
    expect(await pending).toEqual({ el: '#reminders', behavior: 'smooth' })
  })

  it('gives up when the section never appears', async () => {
    vi.useFakeTimers()
    const pending = waitForElement('missing', { timeout: 100 })
    vi.advanceTimersByTime(150)
    expect(await pending).toBeNull()
  })

  it('is the scroll behaviour of the application router', () => {
    const router = createAppRouter(createMemoryHistory(), createPinia())
    expect(router.options.scrollBehavior).toBe(scrollBehavior)
  })
})
