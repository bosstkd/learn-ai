// Story #128 : langue du CONTENU servi par l'API. Les réponses de contenu portent `localization`
// ({ language, fallback, fallbackFields }) : `fallbackFields` liste les champs servis en anglais faute de
// variante dans la langue demandée (clés `course:<id>.title`, `course:<id>.section:<n>.markdown`,
// `question:<id>.prompt`, `card:<id>.front`…). Fonctions pures.

/** Langue réelle d'un champ servi (`lang` HTML) : anglais sans rapport, si le champ est en repli ou demandé en anglais. */
export function contentLang(localization, field) {
  if (!localization || !localization.language || localization.language === 'en') return 'en'
  const fallbacks = localization.fallbackFields ?? []
  return fallbacks.includes(field) ? 'en' : localization.language
}

/**
 * Au moins un champ de la portée (`prefixes` : débuts de clés, ex. `course:python-basics`) servi en anglais ?
 * Sans rapport (ancienne réponse, test) : oui, le contenu est réputé anglais.
 */
export function servedInEnglish(localization, prefixes = []) {
  if (!localization || !localization.language || localization.language === 'en') return true
  const fallbacks = localization.fallbackFields ?? []
  if (!prefixes.length) return fallbacks.length > 0 || localization.fallback === true
  return fallbacks.some((f) => prefixes.some((p) => f.startsWith(p)))
}
