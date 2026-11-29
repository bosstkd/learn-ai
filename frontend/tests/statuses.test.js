import { describe, expect, it } from 'vitest'
import {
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
