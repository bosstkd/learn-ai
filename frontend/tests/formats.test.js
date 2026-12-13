// Story #118 : pluriels (0, 1, 2) selon la règle de chaque langue, dates et heures dans le fuseau du PROFIL,
// nombres et pourcentages par les formats Intl de vue-i18n (75 % en français, 75% en anglais).
import { afterEach, describe, expect, it } from 'vitest'
import {
  displayTimeZone, formatCalendarDay, formatDate, formatNumber, formatPercent, pluralForm, setLocale,
  setProfileTimeZone, tn
} from '../src/i18n'
import { attemptsSummary, formatDateTime, formatDay, formatTime, weekdayLabel } from '../src/components/statuses'
import '../src/examMessages'
import '../src/dashboardMessages'

// espace fine insécable (U+202F) d'Intl en français, avant « % » et entre les milliers
const NNBSP = '\u202f'
// avant « % » : U+00A0 ou U+202F selon la version d'ICU
const SPACE = '[\u00a0\u202f]'

afterEach(() => {
  setLocale('en')
  setProfileTimeZone(null)
})

describe('plurals for 0, 1 and 2', () => {
  it('French: 0 and 1 are singular, 2 is plural', () => {
    setLocale('fr')
    expect(tn('dashboard.flashcards.due', 0)).toBe("0 carte à réviser aujourd'hui")
    expect(tn('dashboard.flashcards.due', 1)).toBe("1 carte à réviser aujourd'hui")
    expect(tn('dashboard.flashcards.due', 2)).toBe("2 cartes à réviser aujourd'hui")
    expect(tn('roadmap.flashcards.due', 0)).toMatch(/^0 carte à réviser/)
    expect(tn('reviews.done', 0)).toContain('0 carte ')
    expect(tn('reviews.done', 2)).toContain('2 cartes')
  })

  it('English: only 1 is singular', () => {
    expect(tn('dashboard.flashcards.due', 0)).toBe('0 cards due today')
    expect(tn('dashboard.flashcards.due', 1)).toBe('1 card due today')
    expect(tn('dashboard.flashcards.due', 2)).toBe('2 cards due today')
  })

  it('follows the CLDR rules of each language', () => {
    expect([0, 1, 2, 1.5].map((n) => pluralForm(n, 'fr'))).toEqual(['one', 'one', 'other', 'one'])
    expect([0, 1, 2, 1.5].map((n) => pluralForm(n, 'en'))).toEqual(['other', 'one', 'other', 'other'])
    expect(pluralForm(1000000, 'fr')).toBe('other') // catégorie « many » ramenée à other
  })

  it('writes large counts with the thousands separator of the language', () => {
    expect(tn('dashboard.flashcards.due', 1234)).toBe('1,234 cards due today')
    setLocale('fr')
    expect(tn('dashboard.flashcards.due', 1234)).toBe(`1${NNBSP}234 cartes à réviser aujourd'hui`)
  })
})

describe('dates in the time zone of the profile', () => {
  it('23:30 UTC is already the next day for a learner in Europe/Paris', () => {
    setProfileTimeZone('Europe/Paris')
    expect(formatDay('2026-12-03T23:30:00Z')).toBe('4 December 2026')
    expect(formatTime('2026-12-03T23:30:00Z')).toBe('00:30')
    setLocale('fr')
    expect(formatDay('2026-12-03T23:30:00Z')).toBe('4 décembre 2026')
    expect(formatDateTime('2026-12-03T23:30:00Z')).toBe('4 décembre 2026 à 00:30')
  })

  it('the same instant stays on the 3rd for a learner in UTC or New York', () => {
    setProfileTimeZone('UTC')
    expect(formatDay('2026-12-03T23:30:00Z')).toBe('3 December 2026')
    expect(formatDateTime('2026-12-03T23:30:00Z')).toBe('3 December 2026, 23:30')
    setProfileTimeZone('America/New_York')
    expect(formatDate('2026-12-03T23:30:00Z', 'time')).toBe('18:30')
  })

  it('without a valid profile time zone, the browser time zone is used', () => {
    expect(setProfileTimeZone('Mars/Olympus')).toBeNull()
    expect(displayTimeZone()).toBe(Intl.DateTimeFormat().resolvedOptions().timeZone)
    expect(setProfileTimeZone('Asia/Tokyo')).toBe('Asia/Tokyo')
    expect(displayTimeZone()).toBe('Asia/Tokyo')
  })

  it('a calendar day is never shifted by the time zone', () => {
    setProfileTimeZone('Pacific/Kiritimati')
    expect(formatCalendarDay('2026-12-03')).toBe('3 December 2026')
    setProfileTimeZone('Pacific/Pago_Pago')
    expect(weekdayLabel('2026-12-07')).toBe('Mon')
    setLocale('fr')
    expect(weekdayLabel('2026-12-07')).toBe('lun.')
    expect(formatCalendarDay('nope')).toBe('nope')
  })

  it('an unreadable date is shown as is', () => {
    expect(formatDay('nope')).toBe('nope')
    expect(formatDateTime(null)).toBe('null')
  })
})

describe('numbers and percentages', () => {
  it('75 % in French, 75% in English', () => {
    expect(formatPercent(75)).toBe('75%')
    setLocale('fr')
    expect(formatPercent(75)).toMatch(new RegExp(`^75${SPACE}%$`))
    expect(formatPercent(null)).toBe('')
  })

  it('numbers use the separator of the language', () => {
    expect(formatNumber(12345)).toBe('12,345')
    setLocale('fr')
    expect(formatNumber(12345)).toBe(`12${NNBSP}345`)
    expect(formatNumber('x')).toBe('x')
  })

  it('exam summaries use the formatted percentages', () => {
    const history = { attempts: 2, bestScorePercent: 100, lastScorePercent: 80 }
    expect(attemptsSummary(history)).toBe('2 attempts · best 100% · last 80%')
    setLocale('fr')
    expect(attemptsSummary(history)).toMatch(new RegExp(`^2 tentatives · meilleur 100${SPACE}% · dernier 80${SPACE}%$`))
  })
})

describe('nested plurals of the dashboard', () => {
  it('"1 tentative, 0 réussie" then "2 tentatives, 2 réussies"', () => {
    setLocale('fr')
    const line = (attempts, passed) => tn('dashboard.exams.attempts', attempts, { passed: tn('dashboard.exams.passed', passed) })
    expect(line(1, 0)).toBe('1 tentative, 0 réussie')
    expect(line(2, 2)).toBe('2 tentatives, 2 réussies')
    setLocale('en')
    expect(line(0, 0)).toBe('0 attempts, 0 passed')
  })
})
