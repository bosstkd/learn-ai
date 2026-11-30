import { describe, expect, it } from 'vitest'
import { validateEmail, validatePassword } from '../src/validation'

describe('validateEmail', () => {
  it('accepts a valid email (surrounding spaces ignored)', () => {
    expect(validateEmail('ada@example.com')).toBeNull()
    expect(validateEmail('  ada@example.com ')).toBeNull()
  })

  it.each(['', '   ', 'ada', 'ada@', 'ada@example', 'a b@example.com'])('rejects %j', (value) => {
    expect(validateEmail(value)).toBeTruthy()
  })
})

describe('validatePassword', () => {
  it.each(['secret123456', 'abcdefghijk1', 'Pass word 2024'])('accepts %j', (value) => {
    expect(validatePassword(value)).toBeNull()
  })

  it.each([
    ['', 'Password is required.'],
    ['abc123', /at least 12 characters/],
    ['secret123', /at least 12 characters/],
    ['abcdefghijkl', /a letter and a digit/],
    ['123456789012', /a letter and a digit/],
    ['a1'.repeat(37), /must not exceed 72/]
  ])('rejects %j', (value, expected) => {
    expect(validatePassword(value)).toMatch(expected)
  })
})
