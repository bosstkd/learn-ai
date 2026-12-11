// Story #61 : édition de code de l'éditeur intégré (fonctions pures).
import { describe, expect, it } from 'vitest'
import { backspace, dedent, editForKey, indent, INDENT, lineCount, newline } from '../src/codeEditing'

describe('code editing (story #61)', () => {
  it('Tab inserts four spaces at the cursor', () => {
    expect(indent('ab', 1, 1)).toEqual({ value: 'a    b', start: 5, end: 5 })
    expect(INDENT).toBe('    ')
  })

  it('Tab indents every selected line and Shift+Tab removes one level', () => {
    const code = 'x = 1\ny = 2\n'
    const indented = indent(code, 0, code.length)
    expect(indented.value).toBe('    x = 1\n    y = 2\n')
    const back = dedent(indented.value, indented.start, indented.end)
    expect(back.value).toBe(code)
    expect(dedent('  x', 2, 2)).toEqual({ value: 'x', start: 0, end: 0 })
    expect(dedent('x', 1, 1)).toEqual({ value: 'x', start: 1, end: 1 })
  })

  it('Enter keeps the indentation and adds a level after a colon', () => {
    expect(newline('    x = 1', 9, 9)).toEqual({ value: '    x = 1\n    ', start: 14, end: 14 })
    expect(newline('def f():', 8, 8).value).toBe('def f():\n    ')
    expect(newline('    if x:  # check', 18, 18).value).toBe('    if x:  # check\n        ')
  })

  it('Backspace in an indentation goes back one level', () => {
    expect(backspace('        ', 8, 8)).toEqual({ value: '    ', start: 4, end: 4 })
    expect(backspace('      ', 6, 6).value).toBe('    ')
    expect(backspace('    x', 5, 5)).toBeNull()
    expect(backspace('    ', 0, 4)).toBeNull()
  })

  it('maps keys to edits and never traps the keyboard after Escape', () => {
    expect(editForKey('Tab', {}, '', 0, 0).value).toBe(INDENT)
    expect(editForKey('Tab', { shiftKey: true }, '    x', 4, 4).value).toBe('x')
    expect(editForKey('Tab', {}, '', 0, 0, true)).toBeNull()
    expect(editForKey('Tab', { ctrlKey: true }, '', 0, 0)).toBeNull()
    expect(editForKey('a', {}, '', 0, 0)).toBeNull()
    expect(editForKey('Enter', { shiftKey: true }, 'x:', 2, 2)).toBeNull()
  })

  it('counts lines', () => {
    expect(lineCount('')).toBe(1)
    expect(lineCount('a\nb\n')).toBe(3)
  })
})
