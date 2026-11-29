// Règles de validation partagées par les formulaires (miroir des contraintes du backend).

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
export const PASSWORD_MIN_LENGTH = 10
export const PASSWORD_MAX_LENGTH = 72

export function validateEmail(value) {
  const email = (value ?? '').trim()
  if (!email) return 'Email is required.'
  if (email.length > 254 || !EMAIL_PATTERN.test(email)) return 'Please enter a valid email address.'
  return null
}

export function validatePassword(value) {
  const password = value ?? ''
  if (!password) return 'Password is required.'
  if (password.length > PASSWORD_MAX_LENGTH) return `Password must not exceed ${PASSWORD_MAX_LENGTH} characters.`
  if (password.length < PASSWORD_MIN_LENGTH || !/\p{L}/u.test(password) || !/\d/.test(password)) {
    return `Password must contain at least ${PASSWORD_MIN_LENGTH} characters, including a letter and a digit.`
  }
  return null
}
