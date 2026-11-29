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
  it.each(['secret1234', 'abcdefghi1', 'Pass word 2024'])('accepts %j', (value) => {
    expect(validatePassword(value)).toBeNull()
  })

  it.each([
    ['', 'Password is required.'],
    ['abc123', /at least 10 characters/],
    ['secret123', /at least 10 characters/],
    ['abcdefghij', /a letter and a digit/],
    ['1234567890', /a letter and a digit/],
    ['a1'.repeat(37), /must not exceed 72/]
  ])('rejects %j', (value, expected) => {
    expect(validatePassword(value)).toMatch(expected)
  })
})
