// Règles de validation partagées par les formulaires (miroir des contraintes du backend).
// Les messages viennent du catalogue i18n (src/i18n.js).
import { t } from './i18n'
import './accessMessages'

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
export const PASSWORD_MIN_LENGTH = 12
export const PASSWORD_MAX_LENGTH = 72

export function validateEmail(value) {
  const email = (value ?? '').trim()
  if (!email) return t('validation.emailRequired')
  if (email.length > 254 || !EMAIL_PATTERN.test(email)) return t('errors.FIELD_INVALID_EMAIL')
  return null
}

export function validatePassword(value) {
  const password = value ?? ''
  if (!password) return t('validation.passwordRequired')
  if (password.length > PASSWORD_MAX_LENGTH) return t('validation.passwordTooLong', { max: PASSWORD_MAX_LENGTH })
  if (password.length < PASSWORD_MIN_LENGTH || !/\p{L}/u.test(password) || !/\d/.test(password)) {
    return t('validation.passwordRule', { min: PASSWORD_MIN_LENGTH })
  }
  return null
}
