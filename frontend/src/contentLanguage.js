// Story #128 : langue du CONTENU servi par l'API. Les réponses de contenu portent `localization`
// ({ language, fallback, fallbackFields }) : `fallbackFields` liste les champs servis en anglais faute de
// variante dans la langue demandée (clés `course:<id>.title`, `course:<id>.section:<n>.markdown`,
// `question:<id>.prompt`, `card:<id>.front`…). Fonctions pures.
import { watch } from 'vue'
import { currentLocale } from './i18n'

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

/**
 * Story #129 : champ (ou liste de champs) servi en repli anglais ? `field` = clé exacte (`course:c.section:1.markdown`)
 * ou racine d'une liste/d'un groupe (`course:c.section:1.keyTakeaways` couvre `…keyTakeaways[0]`, `placement:p.q.x`
 * couvre `…q.x.prompt`). Sans rapport (ancienne réponse) ou contenu demandé en anglais : non.
 */
export function isFallback(localization, field) {
  if (!localization || !localization.language || localization.language === 'en' || !field) return false
  return (localization.fallbackFields ?? []).some((f) => f === field || f.startsWith(`${field}[`) || f.startsWith(`${field}.`))
}

/** Langue de CONTENU demandée à l'API pour une langue d'interface (pseudo-langue et variantes => langue de base). */
export function contentLanguageOf(locale) {
  return typeof locale === 'string' && locale.toLowerCase().startsWith('fr') ? 'fr' : 'en'
}

/** Langue de contenu de l'interface affichée (réactive). */
export function contentLanguage() {
  return contentLanguageOf(currentLocale())
}

/**
 * Story #129 : rappelle `reload` quand la langue de CONTENU change (FR <-> EN) ; l'écran recharge alors ses textes
 * sans perdre son état (position de lecture, réponses en cours). À appeler dans un `setup`.
 */
export function watchContentLanguage(reload) {
  return watch(contentLanguage, (next, previous) => {
    if (next !== previous) reload(next)
  })
}
