// Story #117 : l'intercepteur HTTP traduit le code renvoyé par l'API (errors.<CODE>) dans la langue active ; un code
// inconnu donne le message générique traduit, jamais le texte anglais du serveur.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../src/services/api'
import { setLocale } from '../src/i18n'
import { jsonResponse } from './helpers'

describe('translated API messages', () => {
  let fetchMock

  beforeEach(() => {
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
  })

  afterEach(() => {
    setLocale('en')
    vi.unstubAllGlobals()
  })

  async function failure(body, status = 400) {
    fetchMock.mockReturnValueOnce(jsonResponse(status, body))
    return api.getRoadmap().catch((e) => e)
  }

  it('shows the text of the code in the active language, with its parameters', async () => {
    setLocale('fr')
    const e = await failure({ code: 'AUTH_INVALID_CREDENTIALS', message: 'Invalid email or password.', errors: {} }, 401)
    expect(e).toBeInstanceOf(api.ApiError)
    expect(e.message).toBe('E-mail ou mot de passe incorrect.')
    expect(e.code).toBe('AUTH_INVALID_CREDENTIALS')
    expect(e.serverMessage).toBe('Invalid email or password.')

    const locked = await failure({ code: 'AUTH_ACCOUNT_LOCKED', message: 'Too many…', params: { minutes: 15 }, errors: {} }, 429)
    expect(locked.message).toBe('Trop d\'échecs de connexion. Votre compte est bloqué, réessayez dans 15 min.')

    setLocale('en')
    const exam = await failure({ code: 'EXAM_ATTEMPT_LOCKED', message: 'Please wait…', errors: {} }, 429)
    expect(exam.message).toBe('Please wait before retaking this exam: review the course in the meantime.')
  })

  it('shows a translated generic message for an unknown code, never the raw English text', async () => {
    setLocale('fr')
    const e = await failure({ code: 'FICTITIOUS_CODE_FOR_TEST', message: 'Raw English text.', errors: {} }, 500)
    expect(e.message).toBe('Une erreur est survenue. Réessayez.')
    expect(e.message).not.toContain('Raw English')
    setLocale('en')
    const en = await failure({ code: 'FICTITIOUS_CODE_FOR_TEST', message: 'Raw English text.', errors: {} }, 500)
    expect(en.message).toBe('An error occurred. Please try again.')
    // code mal formé : même repli
    expect((await failure({ code: 'not a code', message: 'Raw.', errors: {} })).message)
      .toBe('An error occurred. Please try again.')
  })

  it('translates the field errors from their codes and keeps uncoded ones', async () => {
    setLocale('fr')
    const e = await failure({
      code: 'EXAM_INVALID_ANSWERS',
      message: 'Invalid exam answers.',
      errors: { q1: 'Your answer is too long (200 characters at most).', q2: 'Unknown question.', q3: 'Raw.', q4: 'x' },
      fieldCodes: { q1: 'EXAM_SHORT_ANSWER_TOO_LONG', q2: 'UNKNOWN_QUESTION', q4: 'FICTITIOUS_CODE_FOR_TEST' },
      fieldParams: { q1: { max: 200 } }
    })
    expect(e.message).toBe('Certaines réponses manquent ou sont invalides.')
    expect(e.fieldErrors).toEqual({
      q1: 'Votre réponse est trop longue (200 caractères au plus).',
      q2: 'Question inconnue.',
      q3: 'Raw.',
      q4: 'Une erreur est survenue. Réessayez.'
    })
  })

  it('keeps the server message when the response has no code (intermediary, old server)', async () => {
    expect((await failure({ message: 'Proxy says no.' }, 502)).message).toBe('Proxy says no.')
    fetchMock.mockReturnValueOnce(Promise.resolve({ ok: false, status: 502, headers: { get: () => null }, json: () => Promise.reject(new Error('html')) }))
    const e = await api.getRoadmap().catch((x) => x)
    expect(e.message).toBe('An unexpected error occurred. Please try again.')
  })

  it('translates the success messages of the API with the same mechanism', () => {
    setLocale('fr')
    expect(api.successMessage({ code: 'AUTH_PASSWORD_RESET_REQUESTED', message: 'If an account…' }))
      .toBe('Si un compte utilise cette adresse, un lien pour choisir un nouveau mot de passe est en route.')
    expect(api.successMessage({ code: 'FICTITIOUS_CODE_FOR_TEST' })).toBeNull()
    expect(api.successMessage(null)).toBeNull()
  })

  it('sends the language and the time zone with the registration (language of the confirmation email)', async () => {
    setLocale('fr')
    fetchMock.mockReturnValueOnce(jsonResponse(201, { email: 'a@b.c' }))
    await api.register('a@b.c', 'secret123456', null)
    const [, options] = fetchMock.mock.calls[0]
    expect(JSON.parse(options.body).locale).toBe('fr')
    expect(options.headers['X-Time-Zone']).toBeTruthy()
  })
})
