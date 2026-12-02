// Textes de l'interface (i18n minimal, sans dépendance). L'interface est en anglais, comme les cours :
// tout message d'erreur ou de validation passe par t(clé) et vit dans un catalogue par langue.
// Ajouter une langue = ajouter un catalogue avec exactement les mêmes clés (vérifié par tests/i18n.test.js).

export const DEFAULT_LOCALE = 'en'

export const messages = {
  en: {
    'validation.emailRequired': 'Email is required.',
    'validation.emailInvalid': 'Please enter a valid email address.',
    'validation.passwordRequired': 'Password is required.',
    'validation.passwordTooLong': 'Password must not exceed {max} characters.',
    'validation.passwordRule': 'Password must contain at least {min} characters, including a letter and a digit.',
    'validation.currentPasswordRequired': 'Current password is required.',
    'validation.passwordsDiffer': 'The two passwords do not match.',
    'validation.passwordUnchanged': 'The new password must be different from the current one.',
    'register.emailTaken': 'This email is already associated with an account.',
    'exam.answerRequired': 'Please answer every question.'
  }
}

let locale = DEFAULT_LOCALE

/** Langue active ; une langue sans catalogue est ignorée. */
export function setLocale(next) {
  if (messages[next]) locale = next
  return locale
}

export function currentLocale() {
  return locale
}

/** Texte de la clé dans la langue active (repli : anglais) ; {nom} est remplacé par params.nom. */
export function t(key, params = {}) {
  const template = messages[locale]?.[key] ?? messages[DEFAULT_LOCALE][key]
  if (template === undefined) throw new Error(`Missing translation: ${key}`)
  return template.replace(/\{(\w+)\}/g, (match, name) => (name in params ? String(params[name]) : match))
}
