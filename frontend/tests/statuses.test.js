import { describe, expect, it } from 'vitest'
import '../src/examMessages'
import {
  correctionRoute, correctionSectionRoute,
  correctAnswer, givenAnswer, mistakesCount, sectionsToReview,
  durationBreakdown, inlineCodeParts,
  isEmptyStepPrerequisite, prerequisiteKey, prerequisiteLabel,
  REVIEW_SESSION_TARGET, elapsedLabel, reviewEstimateMinutes, reviewShortcut,
  STATUSES, courseBadge, formatDuration, isCourseOpenable, statusClass, statusLabel, stepDuration
} from '../src/components/statuses'

describe('status display', () => {
  it('labels the four statuses in English', () => {
    expect(STATUSES.map(statusLabel)).toEqual(['Locked', 'Available', 'In progress', 'Validated'])
  })

  it('keeps an unknown status as is in the label', () => {
    expect(statusLabel('ARCHIVED')).toBe('ARCHIVED')
  })

  it('maps statuses to CSS class suffixes, unknown ones displayed as locked', () => {
    expect(STATUSES.map(statusClass)).toEqual(['locked', 'available', 'in-progress', 'validated'])
    expect(statusClass('ARCHIVED')).toBe('locked')
    expect(statusClass(undefined)).toBe('locked')
  })

  it('shows "Validated by placement" only for a validated course coming from the placement', () => {
    expect(courseBadge({ status: 'VALIDATED', validatedByPlacement: true })).toBe('Validated by placement')
    expect(courseBadge({ status: 'VALIDATED', validatedByPlacement: false })).toBe('Validated')
    expect(courseBadge({ status: 'IN_PROGRESS', validatedByPlacement: true })).toBe('In progress')
    expect(courseBadge({ status: 'AVAILABLE' })).toBe('Available')
  })

  it('lets the learner open every course except locked ones', () => {
    expect(STATUSES.filter((status) => isCourseOpenable({ status }))).toEqual(['AVAILABLE', 'IN_PROGRESS', 'VALIDATED'])
    expect(isCourseOpenable({ status: 'ARCHIVED' })).toBe(false)
  })
})

describe('duration display', () => {
  it('formats estimated durations in minutes and hours', () => {
    expect(formatDuration(45)).toBe('45 min')
    expect(formatDuration(60)).toBe('1 h')
    expect(formatDuration(90)).toBe('1 h 30 min')
    expect(formatDuration(0)).toBe('0 min')
    expect(formatDuration(undefined)).toBe('0 min')
    expect(formatDuration(-5)).toBe('0 min')
  })

  it('sums the estimated duration of a step and what is left to learn', () => {
    const step = {
      courses: [
        { status: 'VALIDATED', durationMinutes: 45 },
        { status: 'IN_PROGRESS', durationMinutes: 40 },
        { status: 'AVAILABLE', durationMinutes: 50 }
      ]
    }
    expect(stepDuration(step)).toEqual({ total: 135, remaining: 90 })
    expect(stepDuration({ courses: [] })).toEqual({ total: 0, remaining: 0 })
    expect(stepDuration({})).toEqual({ total: 0, remaining: 0 })
  })
})

describe('missing prerequisites display', () => {
  it('distinguishes a step without course from a missing course', () => {
    const course = { stepId: 'python', stepTitle: 'Python', courseId: 'python-basics', courseTitle: 'Python Basics' }
    const empty = { stepId: 'math', stepTitle: 'Mathematics', courseId: null, courseTitle: null, emptyStep: true }
    expect(isEmptyStepPrerequisite(course)).toBe(false)
    expect(isEmptyStepPrerequisite(empty)).toBe(true)
    expect(isEmptyStepPrerequisite({ stepId: 'x', stepTitle: 'X' })).toBe(true) // ancien client : courseId absent
    expect(prerequisiteKey(course)).toBe('python-basics')
    expect(prerequisiteKey(empty)).toBe('step:math')
    expect(prerequisiteLabel(course)).toBe('Python Basics')
    expect(prerequisiteLabel(empty)).toBe('Mathematics has no course yet')
  })
})

describe('duration breakdown', () => {
  it('details reading, practice and exam time, omitting empty parts', () => {
    expect(durationBreakdown({ readingMinutes: 12, practiceMinutes: 6, examMinutes: 4 }))
      .toBe('12 min reading · 6 min practice · 4 min exam')
    expect(durationBreakdown({ readingMinutes: 75, practiceMinutes: 0, examMinutes: 5 })).toBe('1 h 15 min reading · 5 min exam')
    expect(durationBreakdown(undefined)).toBe('')
    expect(durationBreakdown({ readingMinutes: 0, practiceMinutes: 0, examMinutes: 0 })).toBe('')
  })
})

describe('spaced review labels', () => {
  it('summarises the attempts and the next review', async () => {
    const { attemptsSummary, nextReviewLabel, formatDay } = await import('../src/components/statuses')
    expect(attemptsSummary(null)).toBeNull()
    expect(attemptsSummary({ attempts: 0 })).toBeNull()
    expect(attemptsSummary({ attempts: 3, bestScorePercent: 100, lastScorePercent: 75 })).toBe('3 attempts · best 100% · last 75%')
    expect(nextReviewLabel({ attempts: 1, nextReviewAt: null })).toBeNull()
    expect(nextReviewLabel({ nextReviewAt: '2026-12-03T10:00:00Z', reviewDue: true })).toBe('Review due now')
    expect(nextReviewLabel({ nextReviewAt: '2026-12-03T10:00:00Z', reviewDue: false })).toBe('Next review: 3 December 2026')
    expect(formatDay('nope')).toBe('nope')
  })
})

describe('inlineCodeParts', () => {
  it('splits text and inline code between backticks', () => {
    expect(inlineCodeParts('Call `f()` then `g`.')).toEqual([
      { text: 'Call ', code: false }, { text: 'f()', code: true }, { text: ' then ', code: false },
      { text: 'g', code: true }, { text: '.', code: false }
    ])
    expect(inlineCodeParts('No code')).toEqual([{ text: 'No code', code: false }])
    expect(inlineCodeParts('A lone ` stays')).toEqual([{ text: 'A lone ` stays', code: false }])
    expect(inlineCodeParts('``')).toEqual([])
    expect(inlineCodeParts(null)).toEqual([])
  })

  it('tells how long to wait before retaking a failed exam (story #23)', async () => {
    const { retryWaitLabel, retryWaitMs, formatDateTime } = await import('../src/components/statuses')
    const at = '2026-12-03T14:10:00Z'
    const now = Date.parse('2026-12-03T14:00:00Z')
    expect(retryWaitMs(at, now)).toBe(600000)
    expect(retryWaitLabel(at, now)).toMatch(/^You can try again in 10 minutes \(at \d\d:\d\d\)\./)
    expect(retryWaitLabel(at, now + 599001)).toContain('in 1 minute (at')
    expect(retryWaitLabel(at, now + 600000)).toBeNull()
    expect(retryWaitLabel(null, now)).toBeNull()
    expect(retryWaitMs('nope', now)).toBe(0)
    expect(formatDateTime('2026-12-02T09:30:00Z')).toContain('2 December 2026, ')
    expect(formatDateTime('nope')).toBe('nope')
  })
})


describe('exam corrections (story #39)', () => {
  const choice = { id: 'q', type: 'CHOICE', options: [{ id: 'a', label: 'Alpha' }, { id: 'b', label: 'Beta' }] }
  const short = { id: 's', type: 'SHORT_ANSWER', options: [] }

  it('labels the given and the correct answers', () => {
    const c = { answer: 'b', correctOptionId: 'a', correct: false }
    expect(givenAnswer(choice, c)).toBe('Beta')
    expect(correctAnswer(choice, c)).toBe('Alpha')
    expect(givenAnswer(short, { answer: 'lambda', expectedAnswer: 'def' })).toBe('lambda')
    expect(correctAnswer(short, { answer: 'lambda', expectedAnswer: 'def' })).toBe('def')
    expect(givenAnswer(choice, null)).toBe('')
  })

  it('lists the sections of the missed questions once, in course order', () => {
    const corrections = [
      { correct: false, section: { order: 3, title: 'C' } },
      { correct: true, section: { order: 1, title: 'A' } },
      { correct: false, section: { order: 2, title: 'B' } },
      { correct: false, section: { order: 3, title: 'C' } },
      { correct: false, section: null }
    ]
    expect(sectionsToReview(corrections)).toEqual([
      { order: 2, title: 'B', mistakes: 1 }, { order: 3, title: 'C', mistakes: 2 }
    ])
    expect(mistakesCount(corrections)).toBe(4)
    expect(sectionsToReview(undefined)).toEqual([])
  })

  it('states the configured retry delay, never a fixed value', async () => {
    const { retryRuleLabel, formatDelay } = await import('../src/components/statuses')
    expect(retryRuleLabel({ retryDelaySeconds: 600 })).toBe('If you do not pass, you can try again after 10 minutes.')
    expect(retryRuleLabel({ retryDelaySeconds: 60 })).toContain('after 1 minute.')
    expect(retryRuleLabel({ retryDelaySeconds: 0 })).toBeNull()
    expect(retryRuleLabel({})).toBeNull()
    expect(retryRuleLabel(null)).toBeNull()
    expect(formatDelay(30)).toBe('30 seconds')
    expect(formatDelay(1)).toBe('1 second')
    expect(formatDelay(7200)).toBe('2 h')
  })
})

describe('reading anchor inside a section (story #112)', () => {
  it('fingerprints the text of a block, whatever its white space', async () => {
    const { blockKey } = await import('../src/components/statuses')
    expect(blockKey('Hello   world\n')).toBe(blockKey('Hello world'))
    expect(blockKey('Hello world')).toMatch(/^[0-9a-f]{8}$/)
    expect(blockKey('Hello world')).not.toBe(blockKey('Hello world!'))
  })

  it('anchors the position to the block at the top of the window and the part of it already read', async () => {
    const { readingAnchor, blockKey } = await import('../src/components/statuses')
    const blocks = [
      { top: -900, height: 300, text: 'A' },
      { top: -600, height: 400, text: 'B' },
      { top: -200, height: 800, text: 'C' },
      { top: 600, height: 100, text: 'D' },
    ]
    expect(readingAnchor(blocks)).toEqual({ block: 2, blockKey: blockKey('C'), blockOffset: 25 })
    // Haut du contenu visible : pas d'ancre (haut de la section).
    expect(readingAnchor([{ top: 10, height: 100, text: 'A' }])).toBeNull()
    expect(readingAnchor([])).toBeNull()
    // Bloc qui commence exactement en haut de la fenêtre : décalage 0.
    expect(readingAnchor([{ top: -100, height: 100, text: 'A' }, { top: 0, height: 50, text: 'B' }])).toEqual({ block: 1, blockKey: blockKey('B'), blockOffset: 0 })
  })

  it('brings the same paragraph back to the top whatever the width of the screen', async () => {
    const { readingAnchor, anchorScrollY } = await import('../src/components/statuses')
    // Écran large : paragraphe « C » (3e bloc) lu au quart.
    const wide = [{ top: 0, height: 300, text: 'A' }, { top: 300, height: 200, text: 'B' }, { top: 500, height: 400, text: 'C' }, { top: 900, height: 2000, text: 'D' }]
    const anchor = readingAnchor(wide.map((b) => ({ ...b, top: b.top - 600 })))
    expect(anchor.block).toBe(2)
    expect(anchor.blockOffset).toBe(25)
    // Écran étroit : les blocs sont plus hauts ; la page revient au quart du MÊME paragraphe.
    const narrow = [{ top: 0, height: 700, text: 'A' }, { top: 700, height: 500, text: 'B' }, { top: 1200, height: 1000, text: 'C' }, { top: 2200, height: 5000, text: 'D' }]
    expect(anchorScrollY(narrow, anchor)).toBe(1200 + 250)
  })

  it('finds the anchored block again when the content around it changed, else falls back', async () => {
    const { readingAnchor, anchorScrollY } = await import('../src/components/statuses')
    const before = [{ top: -500, height: 400, text: 'Intro' }, { top: -100, height: 200, text: 'Key paragraph' }]
    const anchor = readingAnchor(before)
    expect(anchor.block).toBe(1)
    // Deux paragraphes ajoutés avant : le bloc est retrouvé par son empreinte, pas par son index.
    const after = [{ top: 0, height: 100, text: 'New 1' }, { top: 100, height: 100, text: 'New 2' }, { top: 200, height: 400, text: 'Intro' }, { top: 600, height: 200, text: 'Key paragraph' }]
    expect(anchorScrollY(after, anchor)).toBe(600 + 100)
    // Paragraphe réécrit : repli sur l'index s'il existe encore, sinon null (pourcentage de la section).
    const rewritten = [{ top: 0, height: 400, text: 'Intro' }, { top: 400, height: 300, text: 'Rewritten' }]
    expect(anchorScrollY(rewritten, anchor)).toBe(400 + 150)
    expect(anchorScrollY([{ top: 0, height: 10, text: 'Only' }], anchor)).toBeNull()
    expect(anchorScrollY(after, null)).toBeNull()
  })
})

describe('end of a section seen (story #156)', () => {
  it('is reached only once the bottom of the rendered content is inside the window', async () => {
    const { sectionEndReached } = await import('../src/components/statuses')
    expect(sectionEndReached({ top: -1400, height: 2300, bottom: 900 }, 1000)).toBe(true)
    expect(sectionEndReached({ top: 100, height: 500, bottom: 600 }, 1000)).toBe(true) // section courte
    expect(sectionEndReached({ top: -700, height: 2300, bottom: 1600 }, 1000)).toBe(false)
    expect(sectionEndReached({ top: 0, height: 0, bottom: 0 }, 1000)).toBe(false) // pas encore rendue
    expect(sectionEndReached({ top: -3000, height: 2000, bottom: -1000 }, 1000)).toBe(false) // déjà dépassée
    expect(sectionEndReached(null, 1000)).toBe(false)
  })
})

describe('scroll position inside a section (story #110)', () => {
  it('measures how far the section is scrolled, as a whole percentage', async () => {
    const { sectionScrollPercent } = await import('../src/components/statuses')
    expect(sectionScrollPercent({ top: 100, height: 3000 }, 1000)).toBe(0) // haut de section visible
    expect(sectionScrollPercent({ top: -1000, height: 3000 }, 1000)).toBe(50)
    expect(sectionScrollPercent({ top: -2000, height: 3000 }, 1000)).toBe(100)
    expect(sectionScrollPercent({ top: -5000, height: 3000 }, 1000)).toBe(100)
    expect(sectionScrollPercent({ top: -100, height: 800 }, 1000)).toBe(0) // section plus courte que la fenêtre
    expect(sectionScrollPercent(null, 1000)).toBe(0)
  })

  it('turns a saved percentage back into a page position (inverse)', async () => {
    const { sectionScrollPercent, sectionScrollY } = await import('../src/components/statuses')
    expect(sectionScrollY(200, 3000, 1000, 50)).toBe(1200)
    expect(sectionScrollY(200, 3000, 1000, 0)).toBe(200)
    expect(sectionScrollY(200, 3000, 1000, 150)).toBe(2200)
    expect(sectionScrollY(200, 800, 1000, 70)).toBe(200)
    for (const percent of [0, 13, 50, 87, 100]) {
      const y = sectionScrollY(200, 3000, 1000, percent)
      expect(sectionScrollPercent({ top: 200 - y, height: 3000 }, 1000)).toBe(percent)
    }
  })
})

describe('exam correction links (story #27)', () => {
  it('links a correction to its course section and back', () => {
    expect(correctionSectionRoute('python-basics', 2)).toEqual({ name: 'course', params: { courseId: 'python-basics' }, query: { section: '2', from: 'exam' } })
    expect(correctionRoute('python-basics')).toEqual({ name: 'exam', params: { courseId: 'python-basics' }, query: { correction: '1' } })
  })
})

describe('content administration helpers (story #30)', async () => {
  const { adminErrorMessage, blockerLabels, examTemplate } = await import('../src/components/adminContent')
  it('joins the field errors of the server to its message', () => {
    expect(adminErrorMessage({ status: 400, message: 'Invalid course.', fieldErrors: { title: 'Required.', stepId: 'Unknown.' } }))
      .toBe('Invalid course. Required. Unknown.')
    expect(adminErrorMessage({ status: 403, message: 'Access denied.', fieldErrors: {} })).toBe('This page is reserved for administrators.')
    expect(adminErrorMessage({ status: 409, message: 'A course cannot be published without an exam.', fieldErrors: {} }))
      .toBe('A course cannot be published without an exam.')
  })
  it('offers a publishable exam template sized by the server (story #57/#127), mixing the three types', () => {
    const template = examTemplate(15)
    expect(template.map((q) => q.id)).toEqual([...Array.from({ length: 13 }, (_, i) => `q${i + 1}`), 'tf1', 'sa1'])
    expect(new Set(template.map((q) => q.prompt)).size).toBe(15)
    expect(template[0].options.map((o) => o.label)).toHaveLength(3)
    // story #127 : aucune taille écrite côté front, elle suit celle du serveur
    expect(examTemplate(20)).toHaveLength(20)
    expect(() => examTemplate(undefined)).toThrow()
  })
  it('translates the publication blockers by code (story #127)', async () => {
    const { setLocale } = await import('../src/i18n')
    const course = {
      publicationBlockers: ['A course cannot be published until its exam bank has at least 17 questions.', 'Unknown.'],
      blockers: [
        { code: 'CONTENT_EXAM_TOO_SMALL', message: 'A course cannot be published until its exam bank has at least 17 questions.', params: { min: 17 } },
        { code: 'CONTENT_SOMETHING_NEW', message: 'Unknown.', params: {} }
      ]
    }
    expect(blockerLabels(course)).toEqual(course.publicationBlockers)
    setLocale('fr')
    expect(blockerLabels(course)).toEqual([
      'Un cours ne peut pas être publié tant que la banque de son examen compte moins de 17 questions.', 'Unknown.'
    ])
    expect(blockerLabels({ publicationBlockers: ['Old server.'] })).toEqual(['Old server.'])
  })
})

describe('calendarDayLabel (story #113)', () => {
  it('formats a calendar day without shifting it to another time zone', async () => {
    const { calendarDayLabel } = await import('../src/components/statuses')
    expect(calendarDayLabel('2026-12-03')).toBe('3 December 2026')
    expect(calendarDayLabel('not a day')).toBe('not a day')
  })
})

describe('daily review session (story #40)', () => {
  it('keeps a 20-card session under 10 minutes', () => {
    expect(reviewEstimateMinutes(REVIEW_SESSION_TARGET.cards)).toBeLessThan(REVIEW_SESSION_TARGET.minutes)
    expect(reviewEstimateMinutes(20)).toBe(9)
    expect(reviewEstimateMinutes(1)).toBe(1)
    expect(reviewEstimateMinutes(0)).toBe(0)
    // Story #125 : budget calibré par le serveur ; invalide => 25 s par défaut.
    expect(reviewEstimateMinutes(20, 12)).toBe(4)
    expect(reviewEstimateMinutes(20, 0)).toBe(9)
    expect(reviewEstimateMinutes(20, undefined)).toBe(9)
  })

  it('maps the keyboard shortcuts, ignoring typing and modified keys', () => {
    const key = (k, extra = {}) => ({ key: k, target: { tagName: 'BODY' }, ...extra })
    expect(reviewShortcut(key(' '), false)).toBe('flip')
    expect(reviewShortcut(key('Enter'), false)).toBe('flip')
    expect(reviewShortcut(key('1'), false)).toBeNull()
    expect(['1', '2', '3', '4'].map((k) => reviewShortcut(key(k), true))).toEqual(['AGAIN', 'HARD', 'GOOD', 'EASY'])
    expect(reviewShortcut(key(' '), true)).toBeNull()
    expect(reviewShortcut(key('3', { ctrlKey: true }), true)).toBeNull()
    expect(reviewShortcut(key('3', { repeat: true }), true)).toBeNull()
    expect(reviewShortcut(key('3', { target: { tagName: 'INPUT' } }), true)).toBeNull()
  })

  it('labels the session time', () => {
    expect(elapsedLabel(42_000)).toBe('42 s')
    expect(elapsedLabel(365_000)).toBe('6 min 05 s')
    expect(elapsedLabel(null)).toBe('0 s')
  })
})

// Story #44 : action principale du tableau de bord.
describe('dashboardActionRoute', () => {
  it('maps every action of the dashboard to a route', async () => {
    const { dashboardActionRoute, isLessonAction } = await import('../src/components/statuses')
    expect(dashboardActionRoute({ kind: 'REVIEW_FLASHCARDS', count: 3 })).toEqual({ name: 'reviews' })
    expect(dashboardActionRoute({ kind: 'REVIEW_EXAM', courseId: 'c1' })).toEqual({ name: 'exam', params: { courseId: 'c1' } })
    expect(dashboardActionRoute({ kind: 'CONTINUE_COURSE', courseId: 'c1', section: 3 }))
      .toEqual({ name: 'course', params: { courseId: 'c1' }, query: { section: '3' } })
    expect(dashboardActionRoute({ kind: 'CONTINUE_COURSE', courseId: 'c1', section: null })).toEqual({ name: 'course', params: { courseId: 'c1' } })
    expect(dashboardActionRoute({ kind: 'START_COURSE', courseId: 'c1' })).toEqual({ name: 'course', params: { courseId: 'c1' } })
    expect(dashboardActionRoute({ kind: 'ROADMAP_COMPLETED' })).toEqual({ name: 'roadmap' })
    expect(dashboardActionRoute({ kind: 'START_COURSE' })).toEqual({ name: 'roadmap' })
    expect(dashboardActionRoute(null)).toEqual({ name: 'roadmap' })
    expect(isLessonAction({ kind: 'START_COURSE', courseId: 'c1' })).toBe(true)
    expect(isLessonAction({ kind: 'REVIEW_EXAM', courseId: 'c1' })).toBe(false)
    expect(isLessonAction(null)).toBe(false)
  })
})
